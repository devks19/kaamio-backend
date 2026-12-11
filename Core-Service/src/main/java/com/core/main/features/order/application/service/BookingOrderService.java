package com.core.main.features.order.application.service;

import com.core.main.features.catalog.application.service.PricingHistoryService;
import com.core.main.features.catalog.domain.policy.PricingCalculator;
import com.core.main.features.catalog.infrastructure.persistence.entity.ServiceOfferingEntity;
import com.core.main.features.catalog.infrastructure.persistence.repository.JpaServiceOfferingRepository;
import com.core.main.features.lifecycle.application.port.CoreOutboxPort;
import com.core.main.features.order.api.dto.request.AddOrderItemRequest;
import com.core.main.features.order.api.dto.request.CancelBookingRequest;
import com.core.main.features.order.api.dto.request.CreateBookingRequest;
import com.core.main.features.order.api.dto.request.OrderTransitionRequest;
import com.core.main.features.order.api.dto.request.UpdateOrderItemRequest;
import com.core.main.features.order.api.dto.response.BookingResponse;
import com.core.main.features.order.api.dto.response.OrderItemResponse;
import com.core.main.features.order.api.dto.response.OrderResponse;
import com.core.main.features.order.api.dto.response.OrderStatusHistoryResponse;
import com.core.main.features.order.application.port.OrderProviderReleasePort;
import com.core.main.features.order.domain.enums.BookingStatus;
import com.core.main.features.order.domain.enums.OrderStatus;
import com.core.main.features.order.domain.enums.PaymentStatus;
import com.core.main.features.order.domain.enums.RequestStatus;
import com.core.main.features.order.domain.policy.OrderStateTransitionPolicy;
import com.core.main.features.order.infrastructure.persistence.entity.BookingEntity;
import com.core.main.features.order.infrastructure.persistence.entity.OrderEntity;
import com.core.main.features.order.infrastructure.persistence.entity.OrderItemEntity;
import com.core.main.features.order.infrastructure.persistence.entity.OrderStatusHistoryEntity;
import com.core.main.features.order.infrastructure.persistence.entity.ServiceRequestEntity;
import com.core.main.features.order.infrastructure.persistence.repository.JpaBookingRepository;
import com.core.main.features.order.infrastructure.persistence.repository.JpaOrderItemRepository;
import com.core.main.features.order.infrastructure.persistence.repository.JpaOrderRepository;
import com.core.main.features.order.infrastructure.persistence.repository.JpaOrderStatusHistoryRepository;
import com.core.main.features.order.infrastructure.persistence.repository.JpaServiceRequestRepository;
import com.core.main.infrastructure.client.ExternalDirectoryPort;
import com.core.main.infrastructure.config.CoreProperties;
import com.core.main.infrastructure.idempotency.IdempotencyService;
import com.core.main.infrastructure.security.AuthenticatedUser;
import com.core.main.infrastructure.security.SecurityAccessEvaluator;
import com.core.main.shared.constants.MessagingConstants;
import com.core.main.shared.constants.SecurityConstants;
import com.core.main.shared.exception.ConflictException;
import com.core.main.shared.exception.ErrorCode;
import com.core.main.shared.exception.ForbiddenOperationException;
import com.core.main.shared.exception.ResourceNotFoundException;
import com.core.main.shared.exception.ValidationException;
import org.slf4j.MDC;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class BookingOrderService {

    private static final UUID PLACEHOLDER_UUID = new UUID(0L, 0L);

    private final JpaBookingRepository bookingRepository;
    private final JpaOrderRepository orderRepository;
    private final JpaOrderItemRepository orderItemRepository;
    private final JpaOrderStatusHistoryRepository historyRepository;
    private final JpaServiceRequestRepository requestRepository;
    private final JpaServiceOfferingRepository serviceRepository;
    private final PricingHistoryService pricingHistoryService;
    private final ExternalDirectoryPort externalDirectoryPort;
    private final IdempotencyService idempotencyService;
    private final CoreOutboxPort outboxPort;
    private final SecurityAccessEvaluator securityAccessEvaluator;
    private final ObjectProvider<OrderProviderReleasePort> providerReleasePortProvider;
    private final CoreProperties coreProperties;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    public BookingOrderService(
            JpaBookingRepository bookingRepository,
            JpaOrderRepository orderRepository,
            JpaOrderItemRepository orderItemRepository,
            JpaOrderStatusHistoryRepository historyRepository,
            JpaServiceRequestRepository requestRepository,
            JpaServiceOfferingRepository serviceRepository,
            PricingHistoryService pricingHistoryService,
            ExternalDirectoryPort externalDirectoryPort,
            IdempotencyService idempotencyService,
            CoreOutboxPort outboxPort,
            SecurityAccessEvaluator securityAccessEvaluator,
            ObjectProvider<OrderProviderReleasePort> providerReleasePortProvider,
            CoreProperties coreProperties,
            TransactionTemplate transactionTemplate,
            Clock clock
    ) {
        this.bookingRepository = bookingRepository;
        this.orderRepository = orderRepository;
        this.orderItemRepository = orderItemRepository;
        this.historyRepository = historyRepository;
        this.requestRepository = requestRepository;
        this.serviceRepository = serviceRepository;
        this.pricingHistoryService = pricingHistoryService;
        this.externalDirectoryPort = externalDirectoryPort;
        this.idempotencyService = idempotencyService;
        this.outboxPort = outboxPort;
        this.securityAccessEvaluator = securityAccessEvaluator;
        this.providerReleasePortProvider = providerReleasePortProvider;
        this.coreProperties = coreProperties;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
        this.securityAccessEvaluator.registerBookingOwnershipResolver(bookingRepository::existsByIdAndAuthUserId);
        this.securityAccessEvaluator.registerOrderOwnershipResolver(orderRepository::isOwnedByCustomerOrProvider);
    }

    public BookingResponse createBooking(
            CreateBookingRequest request,
            String idempotencyKey,
            Authentication authentication
    ) {
        if (!request.scheduledEndAt().isAfter(request.scheduledStartAt())) {
            throw new ValidationException("scheduledEndAt must be strictly after scheduledStartAt");
        }
        if (request.scheduledStartAt().isBefore(clock.instant().minusSeconds(60))) {
            throw new ValidationException("scheduledStartAt cannot be in the past");
        }
        validateCoordinates(request.latitude(), request.longitude());

        UUID actorUserId = extractActorUserId(authentication);
        boolean privileged = securityAccessEvaluator.hasPermission(authentication, SecurityConstants.PERMISSION_BOOKING_WRITE);

        ExternalDirectoryPort.CustomerSnapshot customerSnapshot =
                externalDirectoryPort.verifyCustomerAndAddress(request.customerId(), request.addressId());

        UUID ownerAuthUserId = actorUserId;
        if (customerSnapshot != null && customerSnapshot.authUserId() != null) {
            if (!privileged && !customerSnapshot.authUserId().equals(actorUserId)) {
                throw new ForbiddenOperationException(
                        ErrorCode.FORBIDDEN,
                        "You cannot submit a booking for another customer's account"
                );
            }
            ownerAuthUserId = customerSnapshot.authUserId();
        }

        Double resolvedLat = request.latitude() != null ? request.latitude()
                : (customerSnapshot != null ? customerSnapshot.addressLatitude() : null);
        Double resolvedLon = request.longitude() != null ? request.longitude()
                : (customerSnapshot != null ? customerSnapshot.addressLongitude() : null);

        UUID finalOwnerAuthUserId = ownerAuthUserId;

        IdempotencyService.ExecutionResult<BookingResponse> result = idempotencyService.execute(
                "BOOKING_CREATE",
                idempotencyKey,
                request,
                BookingResponse.class,
                () -> {
                    UUID effectiveOwnerAuthUserId = finalOwnerAuthUserId;
                    if (request.serviceRequestId() != null) {
                        ServiceRequestEntity req = requestRepository.findByIdForUpdate(request.serviceRequestId())
                                .orElseThrow(() -> new ResourceNotFoundException(
                                        ErrorCode.SERVICE_REQUEST_NOT_FOUND, "Referenced service request not found"
                                ));
                        if (req.getStatus() != RequestStatus.SUBMITTED || bookingRepository.existsByServiceRequestId(req.getId())) {
                            throw new ConflictException(
                                    ErrorCode.BOOKING_UNAVAILABLE,
                                    "Service request is not in SUBMITTED state or was already converted to a booking"
                            );
                        }
                        if (!privileged && req.getAuthUserId() != null && !req.getAuthUserId().equals(actorUserId)) {
                            throw new ForbiddenOperationException(
                                    ErrorCode.FORBIDDEN,
                                    "You cannot create a booking for another user's service request"
                            );
                        }
                        if (!req.getCustomerId().equals(request.customerId()) || !req.getServiceId().equals(request.serviceId())) {
                            throw new ValidationException("Booking customer/service must match the submitted service request");
                        }
                        if ((customerSnapshot == null || customerSnapshot.authUserId() == null) && req.getAuthUserId() != null) {
                            effectiveOwnerAuthUserId = req.getAuthUserId();
                        }
                        req.setStatus(RequestStatus.CONVERTED);
                        requestRepository.saveAndFlush(req);
                    }

                    if (bookingRepository.hasCustomerOverlappingBooking(
                            request.customerId(), request.scheduledStartAt(), request.scheduledEndAt())) {
                        throw new ConflictException(
                                ErrorCode.BOOKING_UNAVAILABLE,
                                "Customer already has an active overlapping booking in this time window"
                        );
                    }

                    ServiceOfferingEntity service = serviceRepository.findById(request.serviceId())
                            .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.SERVICE_NOT_FOUND, "Service not found"));
                    if (!service.isActive() || !service.isAvailable()) {
                        throw new ConflictException(ErrorCode.BOOKING_UNAVAILABLE, "Requested service is not currently available");
                    }

                    BigDecimal qty = request.quantity() != null
                            ? request.quantity()
                            : BigDecimal.valueOf(service.getMinQuantity());
                    PricingCalculator.PricingSnapshot pricing = PricingCalculator.calculate(
                            service, qty, request.proposedQuoteAmount()
                    );

                    Long bkSeq = bookingRepository.nextBookingSequence();
                    Long ordSeq = orderRepository.nextOrderSequence();
                    String bookingCode = "BK-%05d".formatted(bkSeq != null ? bkSeq : 1L);
                    String orderNumber = "ORD-%05d".formatted(ordSeq != null ? ordSeq : 1L);

                    BookingEntity booking = new BookingEntity();
                    booking.setId(UUID.randomUUID());
                    booking.setBookingCode(bookingCode);
                    booking.setServiceRequestId(request.serviceRequestId());
                    booking.setCustomerId(request.customerId());
                    booking.setAuthUserId(effectiveOwnerAuthUserId);
                    booking.setAddressId(request.addressId());
                    booking.setServiceId(service.getId());
                    booking.setStatus(BookingStatus.REQUESTED);
                    booking.setScheduledStartAt(request.scheduledStartAt());
                    booking.setScheduledEndAt(request.scheduledEndAt());
                    booking.setExpiresAt(clock.instant().plus(coreProperties.getOrder().getUnconfirmedBookingExpiry()));
                    BookingEntity savedBooking = bookingRepository.saveAndFlush(booking);

                    OrderEntity order = new OrderEntity();
                    order.setId(UUID.randomUUID());
                    order.setOrderNumber(orderNumber);
                    order.setBookingId(savedBooking.getId());
                    order.setCustomerId(request.customerId());
                    order.setAuthUserId(effectiveOwnerAuthUserId);
                    order.setAddressId(request.addressId());
                    order.setServiceId(service.getId());
                    order.setServiceCodeSnapshot(service.getCode());
                    order.setServiceNameSnapshot(service.getName());
                    order.setPricingModelSnapshot(pricing.pricingModel());
                    order.setPricingVersionSnapshot(pricing.pricingVersion());
                    order.setCurrency(pricing.currency());
                    order.setQuantity(pricing.quantity());
                    order.setBasePriceSnapshot(pricing.basePrice());
                    order.setUnitPriceSnapshot(pricing.unitPrice());
                    order.setSubtotalAmount(pricing.subtotalAmount());
                    order.setPlatformFeeAmount(pricing.platformFeeAmount());
                    order.setTaxAmount(pricing.taxAmount());
                    order.setTotalAmount(pricing.totalAmount());
                    order.setStatus(OrderStatus.REQUESTED);
                    order.setPaymentStatus(PaymentStatus.UNPAID);
                    order.setServiceLatitude(resolvedLat);
                    order.setServiceLongitude(resolvedLon);
                    OrderEntity savedOrder = orderRepository.saveAndFlush(order);

                    OrderItemEntity initialItem = buildOrderItemEntity(savedOrder.getId(), service, pricing, null);
                    orderItemRepository.saveAndFlush(initialItem);

                    pricingHistoryService.recordCalculation(
                            service,
                            pricing,
                            request.proposedQuoteAmount(),
                            "ORDER",
                            savedOrder.getId(),
                            savedOrder.getCustomerId(),
                            actorUserId
                    );

                    recordOrderHistory(savedOrder.getId(), null, OrderStatus.REQUESTED, "Booking created", actorUserId);

                    outboxPort.enqueueEvent(
                            "BOOKING",
                            savedBooking.getId(),
                            MessagingConstants.EVENT_BOOKING_CREATED,
                            MessagingConstants.ROUTING_BOOKING_CREATED,
                            MDC.get(SecurityConstants.MDC_TRACE_ID),
                            Map.of(
                                    "bookingId", savedBooking.getId(),
                                    "bookingCode", savedBooking.getBookingCode(),
                                    "orderId", savedOrder.getId(),
                                    "orderNumber", savedOrder.getOrderNumber(),
                                    "customerId", savedOrder.getCustomerId(),
                                    "serviceId", savedOrder.getServiceId(),
                                    "totalAmount", savedOrder.getTotalAmount(),
                                    "currency", savedOrder.getCurrency(),
                                    "occurredAt", clock.instant().toString()
                            )
                    );

                    return new IdempotencyService.IdempotentOperation<>(
                            savedBooking.getId(),
                            HttpStatus.CREATED.value(),
                            BookingResponse.from(savedBooking, savedOrder)
                    );
                }
        );
        return result.body();
    }

    @Transactional(readOnly = true)
    public BookingResponse getBooking(UUID bookingId) {
        BookingEntity booking = bookingRepository.findById(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.BOOKING_NOT_FOUND, "Booking not found"));
        OrderEntity order = orderRepository.findByBookingId(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.ORDER_NOT_FOUND, "Order not found for booking"));
        return BookingResponse.from(booking, order);
    }

    @Transactional(readOnly = true)
    public Page<BookingResponse> listBookings(
            UUID customerId,
            BookingStatus status,
            Pageable pageable,
            Authentication authentication
    ) {
        boolean privileged = securityAccessEvaluator.hasPermission(authentication, SecurityConstants.PERMISSION_BOOKING_READ);
        UUID actorUserId = extractActorUserId(authentication);
        boolean filterByOwner = !privileged && actorUserId != null;

        Pageable bounded = PageRequest.of(
                Math.max(pageable.getPageNumber(), 0),
                Math.min(Math.max(pageable.getPageSize(), 1), 100),
                Sort.by(Sort.Direction.DESC, "createdAt")
        );

        return bookingRepository.searchBookings(
                filterByOwner,
                actorUserId != null ? actorUserId : PLACEHOLDER_UUID,
                customerId != null,
                customerId != null ? customerId : PLACEHOLDER_UUID,
                status != null,
                status != null ? status : BookingStatus.REQUESTED,
                bounded
        ).map(booking -> {
            OrderEntity order = orderRepository.findByBookingId(booking.getId())
                    .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.ORDER_NOT_FOUND, "Order not found"));
            return BookingResponse.from(booking, order);
        });
    }

    @Transactional
    public BookingResponse confirmBooking(UUID bookingId, Authentication authentication) {
        UUID actorUserId = extractActorUserId(authentication);
        BookingEntity booking = bookingRepository.findByIdForUpdate(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.BOOKING_NOT_FOUND, "Booking not found"));
        OrderEntity order = orderRepository.findByBookingIdForUpdate(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.ORDER_NOT_FOUND, "Order not found for booking"));

        OrderStatus previousStatus = order.getStatus();
        OrderStateTransitionPolicy.validateTransition(previousStatus, OrderStatus.CONFIRMED);

        Instant now = clock.instant();
        if (booking.getExpiresAt() != null && now.isAfter(booking.getExpiresAt())) {
            throw new ConflictException(ErrorCode.BOOKING_UNAVAILABLE, "Booking confirmation window has expired");
        }
        booking.setStatus(BookingStatus.CONFIRMED);
        booking.setConfirmedAt(now);
        order.setStatus(OrderStatus.CONFIRMED);

        BookingEntity savedBooking = bookingRepository.saveAndFlush(booking);
        OrderEntity savedOrder = orderRepository.saveAndFlush(order);

        recordOrderHistory(savedOrder.getId(), previousStatus, OrderStatus.CONFIRMED, "Booking confirmed", actorUserId);

        outboxPort.enqueueEvent(
                "BOOKING",
                savedBooking.getId(),
                MessagingConstants.EVENT_BOOKING_CONFIRMED,
                MessagingConstants.ROUTING_BOOKING_CONFIRMED,
                MDC.get(SecurityConstants.MDC_TRACE_ID),
                Map.of(
                        "bookingId", savedBooking.getId(),
                        "orderId", savedOrder.getId(),
                        "customerId", savedOrder.getCustomerId(),
                        "occurredAt", now.toString()
                )
        );
        emitOrderStatusChanged(savedOrder, previousStatus, OrderStatus.CONFIRMED, "Booking confirmed");
        return BookingResponse.from(savedBooking, savedOrder);
    }

    @Transactional
    public BookingResponse cancelBooking(UUID bookingId, CancelBookingRequest request, Authentication authentication) {
        UUID actorUserId = extractActorUserId(authentication);
        boolean privileged = securityAccessEvaluator.hasPermission(authentication, SecurityConstants.PERMISSION_BOOKING_WRITE);

        BookingEntity booking = bookingRepository.findByIdForUpdate(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.BOOKING_NOT_FOUND, "Booking not found"));
        OrderEntity order = orderRepository.findByBookingIdForUpdate(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.ORDER_NOT_FOUND, "Order not found for booking"));

        OrderStatus previousStatus = order.getStatus();
        OrderStateTransitionPolicy.validateCancellable(previousStatus, privileged);

        Instant now = clock.instant();
        String reason = request != null && request.reason() != null && !request.reason().isBlank()
                ? request.reason().trim()
                : "Cancelled by user";

        booking.setStatus(BookingStatus.CANCELLED);
        booking.setCancelledAt(now);
        booking.setCancellationReason(reason);
        order.setStatus(OrderStatus.CANCELLED);

        BookingEntity savedBooking = bookingRepository.saveAndFlush(booking);
        OrderEntity savedOrder = orderRepository.saveAndFlush(order);

        if (savedOrder.getAssignedProviderId() != null) {
            OrderProviderReleasePort releasePort = providerReleasePortProvider.getIfAvailable();
            if (releasePort != null) {
                releasePort.releaseActiveAssignmentForOrder(savedOrder.getId(), "CANCELLED");
            }
        }

        recordOrderHistory(savedOrder.getId(), previousStatus, OrderStatus.CANCELLED, reason, actorUserId);

        outboxPort.enqueueEvent(
                "BOOKING",
                savedBooking.getId(),
                MessagingConstants.EVENT_BOOKING_CANCELLED,
                MessagingConstants.ROUTING_BOOKING_CANCELLED,
                MDC.get(SecurityConstants.MDC_TRACE_ID),
                Map.of(
                        "bookingId", savedBooking.getId(),
                        "orderId", savedOrder.getId(),
                        "customerId", savedOrder.getCustomerId(),
                        "reason", reason,
                        "occurredAt", now.toString()
                )
        );
        emitOrderStatusChanged(savedOrder, previousStatus, OrderStatus.CANCELLED, reason);
        return BookingResponse.from(savedBooking, savedOrder);
    }

    @Transactional(readOnly = true)
    public OrderResponse getOrder(UUID orderId) {
        OrderEntity order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.ORDER_NOT_FOUND, "Order not found"));
        return OrderResponse.from(order, toItemResponses(orderId));
    }

    @Transactional(readOnly = true)
    public List<OrderItemResponse> listOrderItems(UUID orderId) {
        if (!orderRepository.existsById(orderId)) {
            throw new ResourceNotFoundException(ErrorCode.ORDER_NOT_FOUND, "Order not found");
        }
        return toItemResponses(orderId);
    }

    @Transactional
    public OrderResponse addOrderItem(UUID orderId, AddOrderItemRequest request, Authentication authentication) {
        UUID actorUserId = extractActorUserId(authentication);
        OrderEntity order = lockEditableOrder(orderId);

        ServiceOfferingEntity service = serviceRepository.findById(request.serviceId())
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.SERVICE_NOT_FOUND, "Service not found"));
        if (!service.isActive() || !service.isAvailable()) {
            throw new ConflictException(ErrorCode.BOOKING_UNAVAILABLE, "Requested service is not currently available");
        }
        if (!service.getCurrency().equalsIgnoreCase(order.getCurrency())) {
            throw new ValidationException("Order item currency (" + service.getCurrency() + ") must match order currency (" + order.getCurrency() + ")");
        }

        BigDecimal qty = request.quantity() != null ? request.quantity() : BigDecimal.valueOf(service.getMinQuantity());
        PricingCalculator.PricingSnapshot pricing = PricingCalculator.calculate(service, qty, request.proposedQuoteAmount());

        OrderItemEntity item = buildOrderItemEntity(order.getId(), service, pricing, request.notes());
        OrderItemEntity savedItem = orderItemRepository.saveAndFlush(item);

        pricingHistoryService.recordCalculation(
                service, pricing, request.proposedQuoteAmount(), "ORDER_ITEM", savedItem.getId(), order.getCustomerId(), actorUserId
        );

        OrderEntity updatedOrder = recalculateOrderTotals(order);
        recordOrderHistory(updatedOrder.getId(), updatedOrder.getStatus(), updatedOrder.getStatus(),
                "Added order item " + service.getCode(), actorUserId);
        return OrderResponse.from(updatedOrder, toItemResponses(updatedOrder.getId()));
    }

    @Transactional
    public OrderResponse updateOrderItem(UUID orderId, UUID itemId, UpdateOrderItemRequest request, Authentication authentication) {
        UUID actorUserId = extractActorUserId(authentication);
        OrderEntity order = lockEditableOrder(orderId);
        OrderItemEntity item = orderItemRepository.findByIdAndOrderId(itemId, orderId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.ORDER_NOT_FOUND, "Order item not found"));

        ServiceOfferingEntity service = serviceRepository.findById(item.getServiceId())
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.SERVICE_NOT_FOUND, "Service not found"));
        PricingCalculator.PricingSnapshot pricing = PricingCalculator.calculate(service, request.quantity(), request.proposedQuoteAmount());

        item.setPricingModelSnapshot(pricing.pricingModel());
        item.setPricingVersionSnapshot(pricing.pricingVersion());
        item.setQuantity(pricing.quantity());
        item.setBasePriceSnapshot(pricing.basePrice());
        item.setUnitPriceSnapshot(pricing.unitPrice());
        item.setSubtotalAmount(pricing.subtotalAmount());
        item.setPlatformFeeAmount(pricing.platformFeeAmount());
        item.setTaxAmount(pricing.taxAmount());
        item.setTotalAmount(pricing.totalAmount());
        if (request.notes() != null) {
            item.setNotes(trimToNull(request.notes()));
        }
        orderItemRepository.saveAndFlush(item);

        pricingHistoryService.recordCalculation(
                service, pricing, request.proposedQuoteAmount(), "ORDER_ITEM", item.getId(), order.getCustomerId(), actorUserId
        );

        OrderEntity updatedOrder = recalculateOrderTotals(order);
        recordOrderHistory(updatedOrder.getId(), updatedOrder.getStatus(), updatedOrder.getStatus(),
                "Updated order item " + item.getServiceCodeSnapshot(), actorUserId);
        return OrderResponse.from(updatedOrder, toItemResponses(updatedOrder.getId()));
    }

    @Transactional
    public OrderResponse removeOrderItem(UUID orderId, UUID itemId, Authentication authentication) {
        UUID actorUserId = extractActorUserId(authentication);
        OrderEntity order = lockEditableOrder(orderId);
        OrderItemEntity item = orderItemRepository.findByIdAndOrderId(itemId, orderId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.ORDER_NOT_FOUND, "Order item not found"));

        if (orderItemRepository.countByOrderId(orderId) <= 1) {
            throw new ValidationException("Order must retain at least one item; cancel the booking instead");
        }
        orderItemRepository.delete(item);
        orderItemRepository.flush();

        OrderEntity updatedOrder = recalculateOrderTotals(order);
        recordOrderHistory(updatedOrder.getId(), updatedOrder.getStatus(), updatedOrder.getStatus(),
                "Removed order item " + item.getServiceCodeSnapshot(), actorUserId);
        return OrderResponse.from(updatedOrder, toItemResponses(updatedOrder.getId()));
    }

    /**
     * Expires overdue unconfirmed bookings in bounded batches so stale holds never accumulate indefinitely.
     */
    public int expireOverdueBookings() {
        Instant cutoff = clock.instant();
        List<UUID> candidateIds = bookingRepository.findOverdueBookingIds(
                cutoff, PageRequest.of(0, Math.max(coreProperties.getOrder().getExpiryBatchSize(), 1))
        );
        int expiredCount = 0;
        for (UUID bookingId : candidateIds) {
            Boolean expired = transactionTemplate.execute(tx -> expireSingleBooking(bookingId, clock.instant()));
            if (Boolean.TRUE.equals(expired)) {
                expiredCount++;
            }
        }
        return expiredCount;
    }

    private boolean expireSingleBooking(UUID bookingId, Instant now) {
        BookingEntity booking = bookingRepository.findByIdForUpdate(bookingId).orElse(null);
        OrderEntity order = orderRepository.findByBookingIdForUpdate(bookingId).orElse(null);
        if (booking == null || order == null) {
            return false;
        }
        if (booking.getStatus() != BookingStatus.REQUESTED
                || booking.getExpiresAt() == null
                || booking.getExpiresAt().isAfter(now)) {
            return false;
        }
        OrderStatus previousStatus = order.getStatus();
        OrderStateTransitionPolicy.validateTransition(previousStatus, OrderStatus.EXPIRED);

        booking.setStatus(BookingStatus.EXPIRED);
        order.setStatus(OrderStatus.EXPIRED);
        bookingRepository.saveAndFlush(booking);
        OrderEntity savedOrder = orderRepository.saveAndFlush(order);

        recordOrderHistory(savedOrder.getId(), previousStatus, OrderStatus.EXPIRED,
                "Booking expired after confirmation timeout", null);
        emitOrderStatusChanged(savedOrder, previousStatus, OrderStatus.EXPIRED, "Booking expired after confirmation timeout");
        return true;
    }

    private OrderEntity lockEditableOrder(UUID orderId) {
        OrderEntity order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.ORDER_NOT_FOUND, "Order not found"));
        if (order.getStatus() != OrderStatus.DRAFT && order.getStatus() != OrderStatus.REQUESTED) {
            throw new ConflictException(
                    ErrorCode.ORDER_INVALID_STATE_TRANSITION,
                    "Order items can only be modified while order is DRAFT or REQUESTED (current: " + order.getStatus() + ")"
            );
        }
        if (order.getPaymentStatus() != PaymentStatus.UNPAID && order.getPaymentStatus() != PaymentStatus.FAILED) {
            throw new ConflictException(
                    ErrorCode.PAYMENT_STATE_CONFLICT,
                    "Order items cannot be modified after payment has started"
            );
        }
        return order;
    }

    private OrderEntity recalculateOrderTotals(OrderEntity order) {
        List<OrderItemEntity> items = orderItemRepository.findByOrderIdOrderByCreatedAtAsc(order.getId());
        BigDecimal totalQty = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        BigDecimal subtotal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        BigDecimal fee = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        BigDecimal tax = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        BigDecimal total = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

        for (OrderItemEntity item : items) {
            totalQty = totalQty.add(item.getQuantity());
            subtotal = subtotal.add(item.getSubtotalAmount());
            fee = fee.add(item.getPlatformFeeAmount());
            tax = tax.add(item.getTaxAmount());
            total = total.add(item.getTotalAmount());
        }

        if (!items.isEmpty()) {
            OrderItemEntity primary = items.get(0);
            order.setServiceId(primary.getServiceId());
            order.setServiceCodeSnapshot(primary.getServiceCodeSnapshot());
            order.setServiceNameSnapshot(primary.getServiceNameSnapshot());
            order.setPricingModelSnapshot(primary.getPricingModelSnapshot());
            order.setPricingVersionSnapshot(primary.getPricingVersionSnapshot());
            order.setBasePriceSnapshot(primary.getBasePriceSnapshot());
            order.setUnitPriceSnapshot(primary.getUnitPriceSnapshot());
        }
        order.setQuantity(totalQty.setScale(2, RoundingMode.HALF_UP));
        order.setSubtotalAmount(subtotal.setScale(2, RoundingMode.HALF_UP));
        order.setPlatformFeeAmount(fee.setScale(2, RoundingMode.HALF_UP));
        order.setTaxAmount(tax.setScale(2, RoundingMode.HALF_UP));
        order.setTotalAmount(total.setScale(2, RoundingMode.HALF_UP));
        return orderRepository.saveAndFlush(order);
    }

    private OrderItemEntity buildOrderItemEntity(
            UUID orderId,
            ServiceOfferingEntity service,
            PricingCalculator.PricingSnapshot pricing,
            String notes
    ) {
        OrderItemEntity item = new OrderItemEntity();
        item.setId(UUID.randomUUID());
        item.setOrderId(orderId);
        item.setServiceId(service.getId());
        item.setServiceCodeSnapshot(service.getCode());
        item.setServiceNameSnapshot(service.getName());
        item.setPricingModelSnapshot(pricing.pricingModel());
        item.setPricingVersionSnapshot(pricing.pricingVersion());
        item.setCurrency(pricing.currency());
        item.setQuantity(pricing.quantity());
        item.setBasePriceSnapshot(pricing.basePrice());
        item.setUnitPriceSnapshot(pricing.unitPrice());
        item.setSubtotalAmount(pricing.subtotalAmount());
        item.setPlatformFeeAmount(pricing.platformFeeAmount());
        item.setTaxAmount(pricing.taxAmount());
        item.setTotalAmount(pricing.totalAmount());
        item.setNotes(trimToNull(notes));
        return item;
    }

    private List<OrderItemResponse> toItemResponses(UUID orderId) {
        return orderItemRepository.findByOrderIdOrderByCreatedAtAsc(orderId)
                .stream()
                .map(OrderItemResponse::from)
                .toList();
    }

    private String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    @Transactional(readOnly = true)
    public Page<OrderResponse> listOrders(
            UUID customerId,
            UUID providerId,
            OrderStatus status,
            PaymentStatus paymentStatus,
            Pageable pageable,
            Authentication authentication
    ) {
        boolean privileged = securityAccessEvaluator.hasPermission(authentication, SecurityConstants.PERMISSION_ORDER_READ);
        UUID actorUserId = extractActorUserId(authentication);
        boolean filterByOwner = !privileged && actorUserId != null;

        Pageable bounded = PageRequest.of(
                Math.max(pageable.getPageNumber(), 0),
                Math.min(Math.max(pageable.getPageSize(), 1), 100),
                Sort.by(Sort.Direction.DESC, "createdAt")
        );

        return orderRepository.searchOrders(
                filterByOwner,
                actorUserId != null ? actorUserId : PLACEHOLDER_UUID,
                customerId != null,
                customerId != null ? customerId : PLACEHOLDER_UUID,
                providerId != null,
                providerId != null ? providerId : PLACEHOLDER_UUID,
                status != null,
                status != null ? status : OrderStatus.REQUESTED,
                paymentStatus != null,
                paymentStatus != null ? paymentStatus : PaymentStatus.UNPAID,
                bounded
        ).map(OrderResponse::from);
    }

    @Transactional
    public OrderResponse transitionOrderStatus(
            UUID orderId,
            OrderStatus targetStatus,
            OrderTransitionRequest request,
            Authentication authentication
    ) {
        UUID actorUserId = extractActorUserId(authentication);
        OrderEntity order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.ORDER_NOT_FOUND, "Order not found"));
        BookingEntity booking = bookingRepository.findByIdForUpdate(order.getBookingId())
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.BOOKING_NOT_FOUND, "Booking not found"));

        OrderStatus previousStatus = order.getStatus();
        OrderStateTransitionPolicy.validateTransition(previousStatus, targetStatus);

        order.setStatus(targetStatus);
        if (targetStatus == OrderStatus.COMPLETED) {
            booking.setStatus(BookingStatus.COMPLETED);
        } else if (targetStatus == OrderStatus.FAILED || targetStatus == OrderStatus.REJECTED) {
            booking.setStatus(BookingStatus.FAILED);
        } else if (targetStatus == OrderStatus.EXPIRED) {
            booking.setStatus(BookingStatus.EXPIRED);
        }

        bookingRepository.saveAndFlush(booking);
        OrderEntity savedOrder = orderRepository.saveAndFlush(order);

        if (OrderStateTransitionPolicy.isTerminal(targetStatus) && savedOrder.getAssignedProviderId() != null) {
            OrderProviderReleasePort releasePort = providerReleasePortProvider.getIfAvailable();
            if (releasePort != null) {
                releasePort.releaseActiveAssignmentForOrder(savedOrder.getId(), targetStatus.name());
            }
        }

        String reason = request != null ? request.reason() : ("Transitioned to " + targetStatus);
        recordOrderHistory(savedOrder.getId(), previousStatus, targetStatus, reason, actorUserId);
        emitOrderStatusChanged(savedOrder, previousStatus, targetStatus, reason);
        return OrderResponse.from(savedOrder);
    }

    @Transactional(readOnly = true)
    public Page<OrderStatusHistoryResponse> getOrderHistory(UUID orderId, Pageable pageable) {
        if (!orderRepository.existsById(orderId)) {
            throw new ResourceNotFoundException(ErrorCode.ORDER_NOT_FOUND, "Order not found");
        }
        Pageable bounded = PageRequest.of(
                Math.max(pageable.getPageNumber(), 0),
                Math.min(Math.max(pageable.getPageSize(), 1), 100)
        );
        return historyRepository.findByOrderIdOrderByChangedAtDesc(orderId, bounded)
                .map(OrderStatusHistoryResponse::from);
    }

    private void recordOrderHistory(
            UUID orderId,
            OrderStatus previous,
            OrderStatus next,
            String reason,
            UUID changedBy
    ) {
        OrderStatusHistoryEntity history = new OrderStatusHistoryEntity();
        history.setId(UUID.randomUUID());
        history.setOrderId(orderId);
        history.setPreviousStatus(previous);
        history.setNewStatus(next);
        history.setReason(reason);
        history.setChangedBy(changedBy);
        history.setChangedAt(clock.instant());
        historyRepository.save(history);
    }

    private void emitOrderStatusChanged(OrderEntity order, OrderStatus previous, OrderStatus next, String reason) {
        outboxPort.enqueueEvent(
                "ORDER",
                order.getId(),
                MessagingConstants.EVENT_ORDER_STATUS_CHANGED,
                MessagingConstants.ROUTING_ORDER_STATUS_CHANGED,
                MDC.get(SecurityConstants.MDC_TRACE_ID),
                Map.of(
                        "orderId", order.getId(),
                        "orderNumber", order.getOrderNumber(),
                        "customerId", order.getCustomerId(),
                        "previousStatus", previous != null ? previous.name() : "",
                        "newStatus", next.name(),
                        "reason", reason != null ? reason : "",
                        "occurredAt", clock.instant().toString()
                )
        );
    }

    private void validateCoordinates(Double lat, Double lon) {
        if ((lat == null) != (lon == null)) {
            throw new ValidationException("Both latitude and longitude must be provided together");
        }
        if (lat != null && (lat < -90.0 || lat > 90.0 || lon < -180.0 || lon > 180.0)) {
            throw new ValidationException("Geographic coordinates out of range");
        }
    }

    private UUID extractActorUserId(Authentication authentication) {
        if (authentication != null && authentication.getPrincipal() instanceof AuthenticatedUser user) {
            return user.userId();
        }
        return null;
    }
}
