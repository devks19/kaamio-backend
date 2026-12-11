package com.notification.main.features.notification.application.service;

import com.notification.main.features.notification.api.dto.request.SubmitNotificationRequest;
import com.notification.main.features.notification.api.dto.response.NotificationAttemptResponse;
import com.notification.main.features.notification.api.dto.response.NotificationResponse;
import com.notification.main.features.notification.api.dto.response.NotificationStatusResponse;
import com.notification.main.features.notification.domain.enums.DeliveryStatus;
import com.notification.main.features.notification.domain.enums.NotificationCategory;
import com.notification.main.features.notification.domain.enums.NotificationChannel;
import com.notification.main.features.notification.domain.enums.RecipientType;
import com.notification.main.features.notification.domain.policy.DeliveryStateTransitionPolicy;
import com.notification.main.features.notification.domain.policy.RecipientValidator;
import com.notification.main.features.notification.infrastructure.persistence.entity.NotificationEntity;
import com.notification.main.features.notification.infrastructure.persistence.repository.JpaNotificationAttemptRepository;
import com.notification.main.features.notification.infrastructure.persistence.repository.JpaNotificationRepository;
import com.notification.main.features.preference.application.service.NotificationPreferenceService;
import com.notification.main.features.preference.domain.policy.PreferenceEvaluationPolicy;
import com.notification.main.features.template.application.service.TemplateManagementService;
import com.notification.main.infrastructure.client.UpstreamDirectoryPort;
import com.notification.main.infrastructure.concurrency.SlidingWindowRateLimiter;
import com.notification.main.infrastructure.config.NotificationProperties;
import com.notification.main.infrastructure.observability.NotificationMetrics;
import com.notification.main.infrastructure.security.AuthenticatedUser;
import com.notification.main.infrastructure.security.SecurityAccessEvaluator;
import com.notification.main.shared.constants.SecurityConstants;
import com.notification.main.shared.exception.ConflictException;
import com.notification.main.shared.exception.ErrorCode;
import com.notification.main.shared.exception.ResourceNotFoundException;
import com.notification.main.shared.exception.ValidationException;
import org.slf4j.MDC;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class NotificationApplicationService {

    private static final UUID PLACEHOLDER_UUID = new UUID(0L, 0L);

    private final JpaNotificationRepository notificationRepository;
    private final JpaNotificationAttemptRepository attemptRepository;
    private final TemplateManagementService templateService;
    private final NotificationPreferenceService preferenceService;
    private final UpstreamDirectoryPort upstreamDirectoryPort;
    private final SlidingWindowRateLimiter rateLimiter;
    private final NotificationProperties properties;
    private final NotificationMetrics metrics;
    private final SecurityAccessEvaluator securityAccessEvaluator;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    public NotificationApplicationService(
            JpaNotificationRepository notificationRepository,
            JpaNotificationAttemptRepository attemptRepository,
            TemplateManagementService templateService,
            NotificationPreferenceService preferenceService,
            UpstreamDirectoryPort upstreamDirectoryPort,
            SlidingWindowRateLimiter rateLimiter,
            NotificationProperties properties,
            NotificationMetrics metrics,
            SecurityAccessEvaluator securityAccessEvaluator,
            TransactionTemplate transactionTemplate,
            Clock clock
    ) {
        this.notificationRepository = notificationRepository;
        this.attemptRepository = attemptRepository;
        this.templateService = templateService;
        this.preferenceService = preferenceService;
        this.upstreamDirectoryPort = upstreamDirectoryPort;
        this.rateLimiter = rateLimiter;
        this.properties = properties;
        this.metrics = metrics;
        this.securityAccessEvaluator = securityAccessEvaluator;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
        this.securityAccessEvaluator.registerNotificationOwnershipResolver(notificationRepository::existsByIdAndRecipientUserId);
    }

    public NotificationResponse submitNotification(
            SubmitNotificationRequest request,
            String idempotencyKey,
            Authentication authentication
    ) {
        UUID actorUserId = extractActorUserId(authentication);
        if (actorUserId != null
                && !rateLimiter.tryAcquire("api-submit:" + actorUserId, properties.getRateLimit().getSubmitMaxPerMinute())) {
            throw new ConflictException(ErrorCode.RATE_LIMIT_EXCEEDED, "Notification submission rate limit exceeded");
        }

        String trimmedIdemKey = trimToNull(idempotencyKey);
        if (trimmedIdemKey != null) {
            Optional<NotificationEntity> existing = notificationRepository.findByIdempotencyKey(trimmedIdemKey);
            if (existing.isPresent()) {
                return NotificationResponse.detailed(existing.get(), toAttemptResponses(existing.get().getId()));
            }
        }

        String resolvedDestination = resolveDestinationOutsideTx(
                request.destination(), request.channel(), request.recipientUserId(), request.recipientType()
        );
        return createNotificationRecord(
                null,
                trimmedIdemKey,
                request.recipientUserId(),
                request.recipientType() != null ? request.recipientType() : RecipientType.USER,
                resolvedDestination,
                request.channel(),
                request.category(),
                Boolean.TRUE.equals(request.mandatory()),
                request.templateCode(),
                request.variables(),
                request.subject(),
                request.body(),
                request.scheduledAt(),
                request.expiresAt(),
                MDC.get(SecurityConstants.MDC_TRACE_ID)
        );
    }

    /**
     * Event-driven ingestion entry point deduplicating strictly by eventId.
     */
    public NotificationResponse enqueueFromEvent(
            String eventId,
            UUID recipientUserId,
            RecipientType recipientType,
            String destination,
            NotificationChannel channel,
            NotificationCategory category,
            boolean mandatory,
            String templateCode,
            Map<String, Object> variables,
            String correlationId
    ) {
        String cleanEventId = trimToNull(eventId);
        if (cleanEventId != null) {
            Optional<NotificationEntity> existing = notificationRepository.findByEventId(cleanEventId);
            if (existing.isPresent()) {
                return NotificationResponse.summary(existing.get());
            }
        }
        return createNotificationRecord(
                cleanEventId,
                null,
                recipientUserId,
                recipientType != null ? recipientType : RecipientType.USER,
                destination,
                channel,
                category,
                mandatory,
                templateCode,
                variables,
                null,
                null,
                null,
                null,
                correlationId
        );
    }

    private NotificationResponse createNotificationRecord(
            String eventId,
            String idempotencyKey,
            UUID recipientUserId,
            RecipientType recipientType,
            String rawDestination,
            NotificationChannel channel,
            NotificationCategory category,
            boolean mandatoryFlag,
            String templateCode,
            Map<String, Object> variables,
            String directSubject,
            String directBody,
            Instant requestedScheduledAt,
            Instant requestedExpiresAt,
            String correlationId
    ) {
        String normalizedDestination = RecipientValidator.validateAndNormalize(channel, rawDestination);

        Instant now = clock.instant();
        Instant scheduledAt = requestedScheduledAt != null ? requestedScheduledAt : now;
        Instant expiresAt = requestedExpiresAt != null
                ? requestedExpiresAt
                : scheduledAt.plus(properties.getDelivery().getDefaultTtl());
        if (!expiresAt.isAfter(now)) {
            throw new ValidationException("expiresAt must be in the future");
        }

        UUID templateId = null;
        String resolvedTemplateCode = null;
        Integer templateVersion = null;
        String renderedSubject;
        String renderedBody;

        if (templateCode != null && !templateCode.isBlank()) {
            TemplateManagementService.RenderedTemplateResult rendered =
                    templateService.resolveAndRenderActive(templateCode, channel, variables);
            templateId = rendered.templateId();
            resolvedTemplateCode = rendered.templateCode();
            templateVersion = rendered.templateVersion();
            renderedSubject = rendered.renderedSubject();
            renderedBody = rendered.renderedBody();
        } else {
            if (directBody == null || directBody.isBlank()) {
                throw new ValidationException("Either templateCode or non-blank body is required");
            }
            if (channel == NotificationChannel.EMAIL && (directSubject == null || directSubject.isBlank())) {
                throw new ValidationException("Email notifications require a non-blank subject");
            }
            renderedSubject = trimToNull(directSubject);
            renderedBody = directBody;
        }

        boolean effectiveMandatory = PreferenceEvaluationPolicy.isMandatoryCategory(category, mandatoryFlag);
        PreferenceEvaluationPolicy.PreferenceDecision prefDecision = preferenceService.evaluateDeliveryPermission(
                recipientUserId, channel, category, effectiveMandatory
        );

        UUID finalTemplateId = templateId;
        String finalTemplateCode = resolvedTemplateCode;
        Integer finalTemplateVersion = templateVersion;
        try {
            NotificationResponse created = transactionTemplate.execute(tx -> {
                Long seq = notificationRepository.nextNotificationSequence();
                String ref = "NTF-%05d".formatted(seq != null ? seq : 1L);

                NotificationEntity entity = new NotificationEntity();
                entity.setId(UUID.randomUUID());
                entity.setNotificationReference(ref);
                entity.setEventId(eventId);
                entity.setIdempotencyKey(idempotencyKey);
                entity.setRecipientUserId(recipientUserId);
                entity.setRecipientType(recipientType);
                entity.setRecipientAddress(normalizedDestination);
                entity.setChannel(channel);
                entity.setCategory(category);
                entity.setMandatory(effectiveMandatory);
                entity.setTemplateId(finalTemplateId);
                entity.setTemplateCode(finalTemplateCode);
                entity.setTemplateVersion(finalTemplateVersion);
                entity.setRenderedSubject(renderedSubject);
                entity.setRenderedBody(renderedBody);
                entity.setMaxAttempts(Math.max(properties.getDelivery().getMaxAttempts(), 1));
                entity.setScheduledAt(scheduledAt);
                entity.setExpiresAt(expiresAt);
                entity.setCorrelationId(trimToNull(correlationId));

                if (!prefDecision.allowed()) {
                    entity.setStatus(DeliveryStatus.CANCELLED);
                    entity.setFailureCode("SUPPRESSED_BY_PREFERENCE");
                    entity.setFailureReason(prefDecision.reason());
                } else {
                    entity.setStatus(DeliveryStatus.PENDING);
                }

                NotificationEntity saved = notificationRepository.saveAndFlush(entity);
                return NotificationResponse.detailed(saved, List.of());
            });
            if (created != null && created.status() == DeliveryStatus.PENDING) {
                metrics.incrementAccepted();
            }
            return created;
        } catch (DataIntegrityViolationException ex) {
            if (eventId != null) {
                Optional<NotificationEntity> winner = notificationRepository.findByEventId(eventId);
                if (winner.isPresent()) {
                    return NotificationResponse.summary(winner.get());
                }
            }
            if (idempotencyKey != null) {
                Optional<NotificationEntity> winner = notificationRepository.findByIdempotencyKey(idempotencyKey);
                if (winner.isPresent()) {
                    return NotificationResponse.detailed(winner.get(), toAttemptResponses(winner.get().getId()));
                }
            }
            throw ex;
        }
    }

    @Transactional(readOnly = true)
    public NotificationResponse getNotification(UUID notificationId) {
        NotificationEntity entity = notificationRepository.findById(notificationId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.NOTIFICATION_NOT_FOUND, "Notification not found"));
        return NotificationResponse.detailed(entity, toAttemptResponses(notificationId));
    }

    @Transactional(readOnly = true)
    public NotificationStatusResponse getNotificationStatus(UUID notificationId) {
        NotificationEntity entity = notificationRepository.findById(notificationId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.NOTIFICATION_NOT_FOUND, "Notification not found"));
        return NotificationStatusResponse.from(entity);
    }

    @Transactional(readOnly = true)
    public Page<NotificationResponse> listNotifications(
            UUID recipientUserId,
            NotificationChannel channel,
            NotificationCategory category,
            DeliveryStatus status,
            Pageable pageable,
            Authentication authentication
    ) {
        boolean privileged = securityAccessEvaluator.hasPermission(authentication, SecurityConstants.PERMISSION_NOTIFICATION_READ);
        UUID actorUserId = extractActorUserId(authentication);
        UUID effectiveRecipientId = privileged ? recipientUserId : actorUserId;

        return notificationRepository.searchNotifications(
                effectiveRecipientId != null,
                effectiveRecipientId != null ? effectiveRecipientId : PLACEHOLDER_UUID,
                channel != null,
                channel != null ? channel : NotificationChannel.EMAIL,
                category != null,
                category != null ? category : NotificationCategory.TRANSACTIONAL,
                status != null,
                status != null ? status : DeliveryStatus.PENDING,
                bound(pageable)
        ).map(NotificationResponse::summary);
    }

    @Transactional(readOnly = true)
    public Page<NotificationResponse> listFailedNotifications(NotificationChannel channel, Pageable pageable) {
        return notificationRepository.searchNotifications(
                false,
                PLACEHOLDER_UUID,
                channel != null,
                channel != null ? channel : NotificationChannel.EMAIL,
                false,
                NotificationCategory.TRANSACTIONAL,
                true,
                DeliveryStatus.FAILED,
                bound(pageable)
        ).map(NotificationResponse::summary);
    }

    @Transactional
    public NotificationStatusResponse cancelNotification(UUID notificationId) {
        NotificationEntity entity = notificationRepository.findByIdForUpdate(notificationId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.NOTIFICATION_NOT_FOUND, "Notification not found"));
        DeliveryStateTransitionPolicy.validateTransition(entity.getStatus(), DeliveryStatus.CANCELLED);
        entity.setStatus(DeliveryStatus.CANCELLED);
        entity.setNextRetryAt(null);
        entity.setClaimedBy(null);
        entity.setClaimedAt(null);
        entity.setFailureCode("CANCELLED_BY_USER");
        entity.setFailureReason("Cancelled before delivery");
        return NotificationStatusResponse.from(notificationRepository.saveAndFlush(entity));
    }

    @Transactional
    public NotificationStatusResponse scheduleManualRetry(UUID notificationId) {
        NotificationEntity entity = notificationRepository.findByIdForUpdate(notificationId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.NOTIFICATION_NOT_FOUND, "Notification not found"));
        DeliveryStateTransitionPolicy.validateOperatorManualRetry(entity.getStatus());

        Instant now = clock.instant();
        if (entity.getExpiresAt() != null && !entity.getExpiresAt().isAfter(now)) {
            entity.setExpiresAt(now.plus(properties.getDelivery().getDefaultTtl()));
        }
        entity.setMaxAttempts(Math.max(entity.getMaxAttempts(), entity.getAttemptCount() + 1));
        entity.setStatus(DeliveryStatus.RETRY_SCHEDULED);
        entity.setNextRetryAt(now);
        entity.setClaimedBy(null);
        entity.setClaimedAt(null);
        return NotificationStatusResponse.from(notificationRepository.saveAndFlush(entity));
    }

    private String resolveDestinationOutsideTx(
            String rawDestination,
            NotificationChannel channel,
            UUID recipientUserId,
            RecipientType recipientType
    ) {
        if (rawDestination != null && !rawDestination.isBlank()) {
            return rawDestination;
        }
        if (recipientUserId == null) {
            throw new ValidationException(ErrorCode.INVALID_RECIPIENT, "Either destination or recipientUserId must be provided");
        }
        UpstreamDirectoryPort.RecipientContact contact = switch (recipientType != null ? recipientType : RecipientType.USER) {
            case CUSTOMER -> upstreamDirectoryPort.resolveCustomerContact(recipientUserId);
            case EMPLOYEE -> upstreamDirectoryPort.resolveEmployeeContact(recipientUserId);
            case USER, EXTERNAL -> upstreamDirectoryPort.resolveUserContact(recipientUserId);
        };
        if (contact == null) {
            throw new ValidationException(ErrorCode.INVALID_RECIPIENT, "Unable to resolve recipient contact destination");
        }
        return channel == NotificationChannel.EMAIL ? contact.email() : contact.phoneNumber();
    }

    private List<NotificationAttemptResponse> toAttemptResponses(UUID notificationId) {
        return attemptRepository.findByNotificationIdOrderByAttemptNumberDesc(notificationId)
                .stream()
                .map(NotificationAttemptResponse::from)
                .toList();
    }

    private Pageable bound(Pageable pageable) {
        return PageRequest.of(
                Math.max(pageable.getPageNumber(), 0),
                Math.min(Math.max(pageable.getPageSize(), 1), 100),
                Sort.by(Sort.Direction.DESC, "createdAt")
        );
    }

    private UUID extractActorUserId(Authentication authentication) {
        if (authentication != null && authentication.getPrincipal() instanceof AuthenticatedUser user) {
            return user.userId();
        }
        return null;
    }

    private String trimToNull(String val) {
        if (val == null) return null;
        String trimmed = val.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
