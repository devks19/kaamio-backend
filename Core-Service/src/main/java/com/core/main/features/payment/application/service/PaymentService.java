package com.core.main.features.payment.application.service;

import com.core.main.features.lifecycle.application.port.CoreOutboxPort;
import com.core.main.features.order.domain.enums.OrderStatus;
import com.core.main.features.order.domain.enums.PaymentStatus;
import com.core.main.features.order.infrastructure.persistence.entity.OrderEntity;
import com.core.main.features.order.infrastructure.persistence.repository.JpaOrderRepository;
import com.core.main.features.payment.api.dto.request.InitiatePaymentRequest;
import com.core.main.features.payment.api.dto.request.RefundPaymentRequest;
import com.core.main.features.payment.api.dto.response.PaymentResponse;
import com.core.main.features.payment.api.dto.response.PaymentSummaryResponse;
import com.core.main.features.payment.api.dto.response.PaymentTransactionResponse;
import com.core.main.features.payment.application.port.out.PaymentGatewayPort;
import com.core.main.features.payment.domain.enums.PaymentTransactionType;
import com.core.main.features.payment.domain.policy.PaymentStateTransitionPolicy;
import com.core.main.features.payment.infrastructure.gateway.WebhookSignatureVerifier;
import com.core.main.features.payment.infrastructure.persistence.entity.PaymentEntity;
import com.core.main.features.payment.infrastructure.persistence.entity.PaymentTransactionEntity;
import com.core.main.features.payment.infrastructure.persistence.entity.PaymentWebhookEventEntity;
import com.core.main.features.payment.infrastructure.persistence.repository.JpaPaymentRepository;
import com.core.main.features.payment.infrastructure.persistence.repository.JpaPaymentTransactionRepository;
import com.core.main.features.payment.infrastructure.persistence.repository.JpaPaymentWebhookEventRepository;
import com.core.main.infrastructure.config.CoreProperties;
import com.core.main.infrastructure.idempotency.IdempotencyService;
import com.core.main.infrastructure.idempotency.JpaIdempotencyRecordRepository;
import com.core.main.infrastructure.security.AuthenticatedUser;
import com.core.main.infrastructure.security.SecurityAccessEvaluator;
import com.core.main.shared.constants.MessagingConstants;
import com.core.main.shared.constants.SecurityConstants;
import com.core.main.shared.exception.ConflictException;
import com.core.main.shared.exception.ErrorCode;
import com.core.main.shared.exception.ForbiddenOperationException;
import com.core.main.shared.exception.ResourceNotFoundException;
import com.core.main.shared.exception.ValidationException;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Slf4j
@Service
public class PaymentService {

    private static final String SCOPE_PAYMENT_INITIATE = "PAYMENT_INITIATE";
    private static final UUID PLACEHOLDER_UUID = new UUID(0L, 0L);
    private static final Set<PaymentStatus> BLOCKING_ORDER_PAYMENT_STATUSES = Set.of(
            PaymentStatus.INITIATED,
            PaymentStatus.PENDING,
            PaymentStatus.REQUIRES_RECONCILIATION,
            PaymentStatus.SUCCEEDED,
            PaymentStatus.REFUND_PENDING,
            PaymentStatus.PARTIALLY_REFUNDED,
            PaymentStatus.REFUNDED
    );

    private final JpaPaymentRepository paymentRepository;
    private final JpaPaymentTransactionRepository transactionRepository;
    private final JpaPaymentWebhookEventRepository webhookRepository;
    private final JpaOrderRepository orderRepository;
    private final JpaIdempotencyRecordRepository idempotencyRecordRepository;
    private final PaymentGatewayPort paymentGatewayPort;
    private final WebhookSignatureVerifier webhookSignatureVerifier;
    private final IdempotencyService idempotencyService;
    private final CoreOutboxPort outboxPort;
    private final SecurityAccessEvaluator securityAccessEvaluator;
    private final CoreProperties coreProperties;
    private final TransactionTemplate transactionTemplate;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public PaymentService(
            JpaPaymentRepository paymentRepository,
            JpaPaymentTransactionRepository transactionRepository,
            JpaPaymentWebhookEventRepository webhookRepository,
            JpaOrderRepository orderRepository,
            JpaIdempotencyRecordRepository idempotencyRecordRepository,
            PaymentGatewayPort paymentGatewayPort,
            WebhookSignatureVerifier webhookSignatureVerifier,
            IdempotencyService idempotencyService,
            CoreOutboxPort outboxPort,
            SecurityAccessEvaluator securityAccessEvaluator,
            CoreProperties coreProperties,
            TransactionTemplate transactionTemplate,
            ObjectMapper objectMapper,
            Clock clock
    ) {
        this.paymentRepository = paymentRepository;
        this.transactionRepository = transactionRepository;
        this.webhookRepository = webhookRepository;
        this.orderRepository = orderRepository;
        this.idempotencyRecordRepository = idempotencyRecordRepository;
        this.paymentGatewayPort = paymentGatewayPort;
        this.webhookSignatureVerifier = webhookSignatureVerifier;
        this.idempotencyService = idempotencyService;
        this.outboxPort = outboxPort;
        this.securityAccessEvaluator = securityAccessEvaluator;
        this.coreProperties = coreProperties;
        this.transactionTemplate = transactionTemplate;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.securityAccessEvaluator.registerPaymentOwnershipResolver(paymentRepository::isOwnedByUser);
    }

    /**
     * Two-phase orchestration keeping remote payment gateway I/O OUTSIDE DB transactions.
     */
    public PaymentResponse initiatePayment(
            InitiatePaymentRequest request,
            String idempotencyKey,
            Authentication authentication
    ) {
        UUID actorUserId = extractActorUserId(authentication);
        boolean privileged = securityAccessEvaluator.hasPermission(authentication, SecurityConstants.PERMISSION_PAYMENT_WRITE);
        String provider = normalizeProvider(request.provider());

        IdempotencyService.ExecutionResult<PaymentResponse> step1 = idempotencyService.execute(
                SCOPE_PAYMENT_INITIATE,
                idempotencyKey,
                request,
                PaymentResponse.class,
                () -> {
                    OrderEntity order = orderRepository.findByIdForUpdate(request.orderId())
                            .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.ORDER_NOT_FOUND, "Order not found"));

                    if (!privileged && (order.getAuthUserId() == null || !order.getAuthUserId().equals(actorUserId))) {
                        throw new ForbiddenOperationException(
                                ErrorCode.FORBIDDEN,
                                "You do not have permission to initiate payment for this order"
                        );
                    }
                    if (order.getStatus() == OrderStatus.CANCELLED
                            || order.getStatus() == OrderStatus.REJECTED
                            || order.getStatus() == OrderStatus.EXPIRED
                            || order.getStatus() == OrderStatus.FAILED) {
                        throw new ConflictException(
                                ErrorCode.PAYMENT_STATE_CONFLICT,
                                "Cannot initiate payment for order in status " + order.getStatus()
                        );
                    }
                    if (paymentRepository.existsByOrderIdAndStatusIn(order.getId(), BLOCKING_ORDER_PAYMENT_STATUSES)) {
                        throw new ConflictException(
                                ErrorCode.PAYMENT_STATE_CONFLICT,
                                "An active or completed payment already exists for this order"
                        );
                    }

                    Long seq = paymentRepository.nextPaymentReferenceSequence();
                    String reference = "PAY-%05d".formatted(seq != null ? seq : 1L);

                    PaymentEntity payment = new PaymentEntity();
                    payment.setId(UUID.randomUUID());
                    payment.setPaymentReference(reference);
                    payment.setOrderId(order.getId());
                    payment.setCustomerId(order.getCustomerId());
                    payment.setProvider(provider);
                    payment.setAmount(order.getTotalAmount());
                    payment.setRefundedAmount(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
                    payment.setCurrency(order.getCurrency());
                    payment.setStatus(PaymentStatus.INITIATED);
                    PaymentEntity saved = paymentRepository.saveAndFlush(payment);

                    order.setPaymentStatus(PaymentStatus.INITIATED);
                    orderRepository.saveAndFlush(order);

                    PaymentTransactionEntity txRecord = recordTransaction(
                            saved.getId(), PaymentTransactionType.INITIATE, PaymentStatus.INITIATED,
                            saved.getAmount(), saved.getCurrency(), null, "Payment initiated locally"
                    );

                    return new IdempotencyService.IdempotentOperation<>(
                            saved.getId(),
                            HttpStatus.CREATED.value(),
                            PaymentResponse.from(saved, List.of(PaymentTransactionResponse.from(txRecord)))
                    );
                }
        );

        if (step1.replayed()) {
            return step1.body();
        }

        PaymentResponse reserved = step1.body();
        PaymentGatewayPort.GatewayInitiationResult gatewayResult = paymentGatewayPort.initiatePayment(
                new PaymentGatewayPort.PaymentInitiationCommand(
                        reserved.paymentId(),
                        reserved.orderId(),
                        reserved.paymentReference(),
                        provider,
                        reserved.amount(),
                        reserved.currency(),
                        idempotencyKey
                )
        );

        PaymentResponse finalized = transactionTemplate.execute(tx -> {
            PaymentEntity payment = paymentRepository.findByIdForUpdate(reserved.paymentId())
                    .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.PAYMENT_NOT_FOUND, "Payment not found"));
            OrderEntity order = orderRepository.findByIdForUpdate(payment.getOrderId())
                    .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.ORDER_NOT_FOUND, "Order not found"));

            payment.setProviderPaymentId(gatewayResult.providerPaymentId());
            if (gatewayResult.uncertainTimeout()) {
                payment.setStatus(PaymentStatus.REQUIRES_RECONCILIATION);
                payment.setFailureReason(truncate(gatewayResult.message(), 250));
            } else if (gatewayResult.declined()) {
                payment.setStatus(PaymentStatus.FAILED);
                payment.setFailureReason(truncate(gatewayResult.message(), 250));
            } else {
                payment.setStatus(PaymentStatus.PENDING);
            }

            PaymentEntity savedPayment = paymentRepository.saveAndFlush(payment);
            order.setPaymentStatus(savedPayment.getStatus());
            orderRepository.saveAndFlush(order);

            recordTransaction(
                    savedPayment.getId(),
                    gatewayResult.declined() ? PaymentTransactionType.FAILURE : PaymentTransactionType.PENDING_CONFIRMATION,
                    savedPayment.getStatus(),
                    savedPayment.getAmount(),
                    savedPayment.getCurrency(),
                    savedPayment.getProviderPaymentId(),
                    truncate(gatewayResult.message(), 250)
            );

            if (gatewayResult.declined()) {
                enqueuePaymentEvent(savedPayment, MessagingConstants.EVENT_PAYMENT_FAILED, MessagingConstants.ROUTING_PAYMENT_FAILED);
            } else {
                enqueuePaymentEvent(savedPayment, MessagingConstants.EVENT_PAYMENT_INITIATED, MessagingConstants.ROUTING_PAYMENT_INITIATED);
            }

            PaymentResponse fullResponse = toDetailedResponse(savedPayment);
            updateIdempotencySnapshotIfPresent(idempotencyKey, fullResponse);
            return fullResponse;
        });

        return finalized;
    }

    @Transactional(readOnly = true)
    public PaymentResponse getPayment(UUID paymentId) {
        PaymentEntity entity = paymentRepository.findById(paymentId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.PAYMENT_NOT_FOUND, "Payment not found"));
        return toDetailedResponse(entity);
    }

    @Transactional(readOnly = true)
    public Page<PaymentSummaryResponse> listPayments(
            UUID orderId,
            UUID customerId,
            PaymentStatus status,
            String provider,
            Pageable pageable,
            Authentication authentication
    ) {
        boolean privileged = securityAccessEvaluator.hasPermission(authentication, SecurityConstants.PERMISSION_PAYMENT_READ);
        UUID actorUserId = extractActorUserId(authentication);
        boolean filterByOwner = !privileged && actorUserId != null;
        String cleanProvider = provider != null && !provider.isBlank() ? provider.trim().toUpperCase(Locale.ROOT) : "";

        Pageable bounded = PageRequest.of(
                Math.max(pageable.getPageNumber(), 0),
                Math.min(Math.max(pageable.getPageSize(), 1), 100),
                Sort.by(Sort.Direction.DESC, "createdAt")
        );

        return paymentRepository.searchPayments(
                filterByOwner,
                actorUserId != null ? actorUserId : PLACEHOLDER_UUID,
                orderId != null,
                orderId != null ? orderId : PLACEHOLDER_UUID,
                customerId != null,
                customerId != null ? customerId : PLACEHOLDER_UUID,
                status != null,
                status != null ? status : PaymentStatus.PENDING,
                !cleanProvider.isEmpty(),
                cleanProvider,
                bounded
        ).map(PaymentSummaryResponse::from);
    }

    /**
     * Scheduled batch sweeper reconciling stale REQUIRES_RECONCILIATION payments outside long locks.
     */
    public int reconcilePendingPayments() {
        Instant cutoff = clock.instant().minus(coreProperties.getPayment().getReconciliationMinAge());
        List<UUID> paymentIds = paymentRepository.findPaymentIdsRequiringReconciliation(
                cutoff, PageRequest.of(0, Math.max(coreProperties.getPayment().getReconciliationBatchSize(), 1))
        );
        int processed = 0;
        for (UUID paymentId : paymentIds) {
            try {
                PaymentResponse reconciled = reconcilePayment(paymentId);
                if (reconciled.status() != PaymentStatus.REQUIRES_RECONCILIATION) {
                    processed++;
                }
            } catch (Exception ex) {
                log.warn("Background reconciliation retry deferred for paymentId={}: {}", paymentId, ex.getMessage());
            }
        }
        return processed;
    }

    public PaymentResponse reconcilePayment(UUID paymentId) {
        PaymentEntity current = transactionTemplate.execute(tx ->
                paymentRepository.findById(paymentId)
                        .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.PAYMENT_NOT_FOUND, "Payment not found"))
        );

        if (current.getStatus() == PaymentStatus.SUCCEEDED
                || current.getStatus() == PaymentStatus.FAILED
                || current.getStatus() == PaymentStatus.CANCELLED
                || current.getStatus() == PaymentStatus.REFUNDED) {
            return getPayment(paymentId);
        }

        PaymentGatewayPort.GatewayStatusResult statusResult = paymentGatewayPort.fetchPaymentStatus(
                current.getProvider(), current.getProviderPaymentId()
        );

        return transactionTemplate.execute(tx -> {
            PaymentEntity locked = paymentRepository.findByIdForUpdate(paymentId)
                    .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.PAYMENT_NOT_FOUND, "Payment not found"));
            if (!PaymentStateTransitionPolicy.canApplyWebhook(locked.getStatus(), statusResult.authoritativeStatus())) {
                return toDetailedResponse(locked);
            }
            OrderEntity order = orderRepository.findByIdForUpdate(locked.getOrderId())
                    .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.ORDER_NOT_FOUND, "Order not found"));

            locked.setStatus(statusResult.authoritativeStatus());
            if (statusResult.authoritativeStatus() == PaymentStatus.FAILED) {
                locked.setFailureReason(truncate(statusResult.message(), 250));
            }
            PaymentEntity saved = paymentRepository.saveAndFlush(locked);
            order.setPaymentStatus(saved.getStatus());
            orderRepository.saveAndFlush(order);

            recordTransaction(
                    saved.getId(),
                    PaymentTransactionType.RECONCILE,
                    saved.getStatus(),
                    saved.getAmount(),
                    saved.getCurrency(),
                    saved.getProviderPaymentId(),
                    truncate(statusResult.message(), 250)
            );

            if (saved.getStatus() == PaymentStatus.SUCCEEDED) {
                enqueuePaymentEvent(saved, MessagingConstants.EVENT_PAYMENT_SUCCEEDED, MessagingConstants.ROUTING_PAYMENT_SUCCEEDED);
            } else if (saved.getStatus() == PaymentStatus.FAILED) {
                enqueuePaymentEvent(saved, MessagingConstants.EVENT_PAYMENT_FAILED, MessagingConstants.ROUTING_PAYMENT_FAILED);
            }
            return toDetailedResponse(saved);
        });
    }

    public PaymentResponse cancelPayment(UUID paymentId) {
        PaymentEntity current = transactionTemplate.execute(tx -> {
            PaymentEntity p = paymentRepository.findById(paymentId)
                    .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.PAYMENT_NOT_FOUND, "Payment not found"));
            PaymentStateTransitionPolicy.assertCancellable(p.getStatus());
            return p;
        });

        paymentGatewayPort.cancelPayment(current.getProvider(), current.getProviderPaymentId());

        return transactionTemplate.execute(tx -> {
            PaymentEntity locked = paymentRepository.findByIdForUpdate(paymentId)
                    .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.PAYMENT_NOT_FOUND, "Payment not found"));
            PaymentStateTransitionPolicy.assertCancellable(locked.getStatus());
            OrderEntity order = orderRepository.findByIdForUpdate(locked.getOrderId())
                    .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.ORDER_NOT_FOUND, "Order not found"));

            locked.setStatus(PaymentStatus.CANCELLED);
            PaymentEntity saved = paymentRepository.saveAndFlush(locked);
            order.setPaymentStatus(PaymentStatus.CANCELLED);
            orderRepository.saveAndFlush(order);

            recordTransaction(saved.getId(), PaymentTransactionType.CANCEL, PaymentStatus.CANCELLED,
                    saved.getAmount(), saved.getCurrency(), saved.getProviderPaymentId(), "Payment cancelled");
            return toDetailedResponse(saved);
        });
    }

    public PaymentResponse refundPayment(UUID paymentId, RefundPaymentRequest request, String idempotencyKey) {
        String refundScope = "REFUND:" + paymentId;
        var existing = idempotencyService.findReplayable(refundScope, idempotencyKey, request, PaymentResponse.class);
        if (existing.isPresent()) {
            return existing.get().body();
        }

        BigDecimal requestedRefund = request.amount().setScale(2, RoundingMode.HALF_UP);

        PaymentEntity snapshot = transactionTemplate.execute(tx -> {
            PaymentEntity p = paymentRepository.findById(paymentId)
                    .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.PAYMENT_NOT_FOUND, "Payment not found"));
            PaymentStateTransitionPolicy.assertRefundable(p.getStatus());
            BigDecimal remaining = p.getAmount().subtract(p.getRefundedAmount());
            if (requestedRefund.compareTo(remaining) > 0) {
                throw new ValidationException("Refund amount exceeds remaining refundable balance (" + remaining + ")");
            }
            return p;
        });

        String gatewayIdempotencyKey = (idempotencyKey != null && !idempotencyKey.isBlank())
                ? "REFUND:" + paymentId + ":" + idempotencyKey.trim()
                : "REFUND:" + paymentId + ":" + UUID.randomUUID();

        PaymentGatewayPort.GatewayRefundResult gatewayRefund = paymentGatewayPort.initiateRefund(
                snapshot.getProvider(),
                snapshot.getProviderPaymentId(),
                requestedRefund,
                snapshot.getCurrency(),
                gatewayIdempotencyKey
        );
        if (!gatewayRefund.succeeded()) {
            throw new ConflictException(
                    ErrorCode.PAYMENT_STATE_CONFLICT,
                    gatewayRefund.message() != null ? gatewayRefund.message() : "Refund was rejected or uncertain"
            );
        }

        IdempotencyService.ExecutionResult<PaymentResponse> exec = idempotencyService.execute(
                refundScope,
                idempotencyKey,
                request,
                PaymentResponse.class,
                () -> {
                    PaymentEntity locked = paymentRepository.findByIdForUpdate(paymentId)
                            .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.PAYMENT_NOT_FOUND, "Payment not found"));
                    PaymentStateTransitionPolicy.assertRefundable(locked.getStatus());
                    BigDecimal remaining = locked.getAmount().subtract(locked.getRefundedAmount());
                    if (requestedRefund.compareTo(remaining) > 0) {
                        throw new ConflictException(ErrorCode.PAYMENT_STATE_CONFLICT, "Concurrent refund exceeded refundable balance");
                    }

                    BigDecimal newRefundedTotal = locked.getRefundedAmount().add(requestedRefund).setScale(2, RoundingMode.HALF_UP);
                    locked.setRefundedAmount(newRefundedTotal);
                    PaymentStatus nextStatus = newRefundedTotal.compareTo(locked.getAmount()) == 0
                            ? PaymentStatus.REFUNDED
                            : PaymentStatus.PARTIALLY_REFUNDED;
                    locked.setStatus(nextStatus);
                    PaymentEntity saved = paymentRepository.saveAndFlush(locked);

                    OrderEntity order = orderRepository.findByIdForUpdate(locked.getOrderId())
                            .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.ORDER_NOT_FOUND, "Order not found"));
                    order.setPaymentStatus(nextStatus);
                    orderRepository.saveAndFlush(order);

                    recordTransaction(
                            saved.getId(),
                            PaymentTransactionType.REFUND,
                            nextStatus,
                            requestedRefund,
                            saved.getCurrency(),
                            gatewayRefund.refundReference(),
                            request.reason() != null ? truncate(request.reason(), 250) : "Refund completed"
                    );
                    enqueuePaymentEvent(saved, MessagingConstants.EVENT_REFUND_COMPLETED, MessagingConstants.ROUTING_REFUND_COMPLETED);
                    PaymentResponse response = toDetailedResponse(saved);
                    return new IdempotencyService.IdempotentOperation<>(saved.getId(), HttpStatus.OK.value(), response);
                }
        );
        return exec.body();
    }

    /**
     * Verifies HMAC-SHA256 signature FIRST, deduplicates webhook events idempotently,
     * and applies non-regressive state transitions.
     */
    public boolean processWebhook(String provider, String rawPayload, String signatureHeader) {
        webhookSignatureVerifier.verifyOrThrow(provider, rawPayload, signatureHeader);

        JsonNode payload;
        try {
            payload = objectMapper.readTree(rawPayload);
        } catch (Exception ex) {
            throw new ValidationException("Malformed webhook JSON payload");
        }

        String eventId = readText(payload, "eventId");
        String eventType = readText(payload, "eventType");
        if (eventId == null || eventId.isBlank() || eventType == null || eventType.isBlank()) {
            throw new ValidationException("Webhook requires non-blank eventId and eventType");
        }

        String normalizedProvider = normalizeProvider(provider);
        String providerPaymentId = readText(payload, "providerPaymentId");
        String paymentIdText = readText(payload, "paymentId");
        Instant occurredAt = parseOccurredAt(readText(payload, "occurredAt"));
        String reason = readText(payload, "reason");

        Boolean processed = transactionTemplate.execute(tx -> {
            if (webhookRepository.existsByProviderIgnoreCaseAndProviderEventId(normalizedProvider, eventId)) {
                return false;
            }

            PaymentWebhookEventEntity webhook = new PaymentWebhookEventEntity();
            webhook.setId(UUID.randomUUID());
            webhook.setProvider(normalizedProvider);
            webhook.setProviderEventId(eventId);
            webhook.setEventType(eventType);
            webhook.setSignatureVerified(true);
            webhook.setPayload(rawPayload);
            try {
                webhookRepository.saveAndFlush(webhook);
            } catch (DataIntegrityViolationException ex) {
                return false;
            }

            PaymentEntity payment = resolveWebhookTargetPayment(normalizedProvider, providerPaymentId, paymentIdText);
            if (payment.getLastWebhookAt() != null && occurredAt.isBefore(payment.getLastWebhookAt())) {
                log.info("Ignoring out-of-order webhook eventId={} for paymentId={}", eventId, payment.getId());
                return true;
            }

            PaymentStatus targetStatus = mapWebhookEventToStatus(eventType);
            if (!PaymentStateTransitionPolicy.canApplyWebhook(payment.getStatus(), targetStatus)) {
                log.info("Ignoring non-applicable webhook transition {} -> {} for paymentId={}",
                        payment.getStatus(), targetStatus, payment.getId());
                return true;
            }

            payment.setStatus(targetStatus);
            payment.setLastWebhookAt(occurredAt);
            if (targetStatus == PaymentStatus.FAILED && reason != null) {
                payment.setFailureReason(truncate(reason, 250));
            }
            PaymentEntity savedPayment = paymentRepository.saveAndFlush(payment);

            OrderEntity order = orderRepository.findByIdForUpdate(savedPayment.getOrderId())
                    .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.ORDER_NOT_FOUND, "Order not found"));
            order.setPaymentStatus(targetStatus);
            orderRepository.saveAndFlush(order);

            PaymentTransactionType txType = targetStatus == PaymentStatus.SUCCEEDED
                    ? PaymentTransactionType.CAPTURE
                    : (targetStatus == PaymentStatus.FAILED ? PaymentTransactionType.FAILURE : PaymentTransactionType.CANCEL);

            recordTransaction(savedPayment.getId(), txType, targetStatus, savedPayment.getAmount(),
                    savedPayment.getCurrency(), savedPayment.getProviderPaymentId(), "Webhook event: " + eventType);

            if (targetStatus == PaymentStatus.SUCCEEDED) {
                enqueuePaymentEvent(savedPayment, MessagingConstants.EVENT_PAYMENT_SUCCEEDED, MessagingConstants.ROUTING_PAYMENT_SUCCEEDED);
            } else if (targetStatus == PaymentStatus.FAILED) {
                enqueuePaymentEvent(savedPayment, MessagingConstants.EVENT_PAYMENT_FAILED, MessagingConstants.ROUTING_PAYMENT_FAILED);
            }
            return true;
        });

        return Boolean.TRUE.equals(processed);
    }

    private PaymentEntity resolveWebhookTargetPayment(String provider, String providerPaymentId, String paymentIdText) {
        if (providerPaymentId != null && !providerPaymentId.isBlank()) {
            return paymentRepository.findByProviderAndProviderPaymentIdForUpdate(provider, providerPaymentId)
                    .orElseThrow(() -> new ResourceNotFoundException(
                            ErrorCode.PAYMENT_NOT_FOUND, "Payment not found for providerPaymentId " + providerPaymentId
                    ));
        }
        if (paymentIdText != null && !paymentIdText.isBlank()) {
            return paymentRepository.findByIdForUpdate(UUID.fromString(paymentIdText))
                    .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.PAYMENT_NOT_FOUND, "Payment not found"));
        }
        throw new ValidationException("Webhook requires providerPaymentId or paymentId");
    }

    private PaymentStatus mapWebhookEventToStatus(String eventType) {
        return switch (eventType.trim().toUpperCase(Locale.ROOT)) {
            case "PAYMENT_SUCCEEDED", "PAYMENT.SUCCEEDED" -> PaymentStatus.SUCCEEDED;
            case "PAYMENT_FAILED", "PAYMENT.FAILED" -> PaymentStatus.FAILED;
            case "PAYMENT_CANCELLED", "PAYMENT.CANCELLED" -> PaymentStatus.CANCELLED;
            default -> throw new ValidationException("Unsupported webhook eventType: " + eventType);
        };
    }

    private void updateIdempotencySnapshotIfPresent(String idempotencyKey, PaymentResponse fullResponse) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return;
        }
        idempotencyRecordRepository.findByScopeAndIdempotencyKey(SCOPE_PAYMENT_INITIATE, idempotencyKey.trim())
                .ifPresent(record -> {
                    record.setResponseBody(objectMapper.writeValueAsString(fullResponse));
                    idempotencyRecordRepository.saveAndFlush(record);
                });
    }

    private PaymentTransactionEntity recordTransaction(
            UUID paymentId,
            PaymentTransactionType type,
            PaymentStatus status,
            BigDecimal amount,
            String currency,
            String extRef,
            String notes
    ) {
        PaymentTransactionEntity tx = new PaymentTransactionEntity();
        tx.setId(UUID.randomUUID());
        tx.setPaymentId(paymentId);
        tx.setTransactionType(type);
        tx.setStatus(status);
        tx.setAmount(amount);
        tx.setCurrency(currency);
        tx.setExternalReference(extRef);
        tx.setNotes(notes);
        tx.setCreatedAt(clock.instant());
        return transactionRepository.saveAndFlush(tx);
    }

    private void enqueuePaymentEvent(PaymentEntity payment, String eventType, String routingKey) {
        outboxPort.enqueueEvent(
                "PAYMENT",
                payment.getId(),
                eventType,
                routingKey,
                MDC.get(SecurityConstants.MDC_TRACE_ID),
                Map.of(
                        "paymentId", payment.getId(),
                        "paymentReference", payment.getPaymentReference(),
                        "orderId", payment.getOrderId(),
                        "customerId", payment.getCustomerId(),
                        "provider", payment.getProvider(),
                        "amount", payment.getAmount(),
                        "refundedAmount", payment.getRefundedAmount(),
                        "currency", payment.getCurrency(),
                        "status", payment.getStatus().name(),
                        "occurredAt", clock.instant().toString()
                )
        );
    }

    private PaymentResponse toDetailedResponse(PaymentEntity entity) {
        List<PaymentTransactionResponse> txs = transactionRepository.findByPaymentIdOrderByCreatedAtDesc(entity.getId())
                .stream()
                .map(PaymentTransactionResponse::from)
                .toList();
        return PaymentResponse.from(entity, txs);
    }

    private String normalizeProvider(String raw) {
        if (raw == null || raw.isBlank()) {
            return "SANDBOX";
        }
        return raw.trim().toUpperCase(Locale.ROOT);
    }

    private Instant parseOccurredAt(String raw) {
        if (raw != null && !raw.isBlank()) {
            try {
                return Instant.parse(raw.trim());
            } catch (Exception ignored) {
                // fallback
            }
        }
        return clock.instant();
    }

    private String readText(JsonNode node, String field) {
        JsonNode child = node.get(field);
        return (child == null || child.isNull()) ? null : child.asString();
    }

    private UUID extractActorUserId(Authentication authentication) {
        if (authentication != null && authentication.getPrincipal() instanceof AuthenticatedUser user) {
            return user.userId();
        }
        return null;
    }

    private String truncate(String s, int maxLen) {
        if (s == null || s.length() <= maxLen) return s;
        return s.substring(0, maxLen);
    }
}
