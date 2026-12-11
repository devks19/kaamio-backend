package com.core.main.features.assignment.application.service;

import com.core.main.features.assignment.api.dto.request.AssignProviderRequest;
import com.core.main.features.assignment.api.dto.request.ProviderAssignmentResponseDecision;
import com.core.main.features.assignment.api.dto.request.ReassignProviderRequest;
import com.core.main.features.assignment.api.dto.response.ProviderAssignmentResponse;
import com.core.main.features.assignment.domain.enums.AssignmentStatus;
import com.core.main.features.assignment.domain.enums.ProviderSourceType;
import com.core.main.features.assignment.domain.policy.ProviderScoringPolicy;
import com.core.main.features.assignment.infrastructure.persistence.entity.ProviderAssignmentEntity;
import com.core.main.features.assignment.infrastructure.persistence.entity.ProviderAvailabilityEntity;
import com.core.main.features.assignment.infrastructure.persistence.repository.JpaProviderAssignmentRepository;
import com.core.main.features.assignment.infrastructure.persistence.repository.JpaProviderAvailabilityRepository;
import com.core.main.features.assignment.infrastructure.persistence.repository.JpaProviderCapabilityRepository;
import com.core.main.features.lifecycle.application.port.CoreOutboxPort;
import com.core.main.features.order.domain.enums.OrderStatus;
import com.core.main.features.order.domain.policy.OrderStateTransitionPolicy;
import com.core.main.features.order.infrastructure.persistence.entity.BookingEntity;
import com.core.main.features.order.infrastructure.persistence.entity.OrderEntity;
import com.core.main.features.order.infrastructure.persistence.entity.OrderStatusHistoryEntity;
import com.core.main.features.order.infrastructure.persistence.repository.JpaBookingRepository;
import com.core.main.features.order.infrastructure.persistence.repository.JpaOrderRepository;
import com.core.main.features.order.infrastructure.persistence.repository.JpaOrderStatusHistoryRepository;
import com.core.main.infrastructure.client.ExternalDirectoryPort;
import com.core.main.infrastructure.idempotency.IdempotencyService;
import com.core.main.infrastructure.security.AuthenticatedUser;
import com.core.main.shared.constants.MessagingConstants;
import com.core.main.shared.constants.SecurityConstants;
import com.core.main.shared.exception.ConflictException;
import com.core.main.shared.exception.ErrorCode;
import com.core.main.shared.exception.ForbiddenOperationException;
import com.core.main.shared.exception.ResourceNotFoundException;
import com.core.main.shared.exception.ValidationException;
import lombok.RequiredArgsConstructor;
import org.slf4j.MDC;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ProviderAssignmentService {

    private static final double DEFAULT_SEARCH_RADIUS_KM = 100.0;
    private static final Set<AssignmentStatus> ACTIVE_STATUSES = Set.of(
            AssignmentStatus.ASSIGNED,
            AssignmentStatus.ACCEPTED,
            AssignmentStatus.IN_PROGRESS
    );

    private final JpaOrderRepository orderRepository;
    private final JpaBookingRepository bookingRepository;
    private final JpaOrderStatusHistoryRepository historyRepository;
    private final JpaProviderAvailabilityRepository availabilityRepository;
    private final JpaProviderCapabilityRepository capabilityRepository;
    private final JpaProviderAssignmentRepository assignmentRepository;
    private final ExternalDirectoryPort externalDirectoryPort;
    private final IdempotencyService idempotencyService;
    private final CoreOutboxPort outboxPort;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    /**
     * Idempotent, concurrency-safe provider assignment using bounded DB candidate filtering,
     * deterministic ranking, and pessimistic row locks preventing capacity over-allocation.
     */
    public ProviderAssignmentResponse assignOrder(
            UUID orderId,
            AssignProviderRequest request,
            String idempotencyKey,
            Authentication authentication
    ) {
        UUID actorUserId = extractActorUserId(authentication);
        AssignProviderRequest effectiveRequest = request != null ? request : new AssignProviderRequest(null, null);

        if (effectiveRequest.providerId() != null) {
            verifyRemoteEmployeeIfApplicable(effectiveRequest.providerId());
        }

        IdempotencyService.ExecutionResult<ProviderAssignmentResponse> res = idempotencyService.execute(
                "ORDER_ASSIGN:" + orderId,
                idempotencyKey,
                effectiveRequest,
                ProviderAssignmentResponse.class,
                () -> {
                    OrderEntity order = orderRepository.findByIdForUpdate(orderId)
                            .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.ORDER_NOT_FOUND, "Order not found"));
                    BookingEntity booking = bookingRepository.findById(order.getBookingId())
                            .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.BOOKING_NOT_FOUND, "Booking not found"));

                    if (order.getStatus() == OrderStatus.ASSIGNED && effectiveRequest.providerId() != null
                            && effectiveRequest.providerId().equals(order.getAssignedProviderId())) {
                        ProviderAssignmentEntity existing = assignmentRepository
                                .findActiveByOrderIdForUpdate(orderId, ACTIVE_STATUSES)
                                .orElseThrow(() -> new ConflictException(
                                        ErrorCode.DATA_CONFLICT, "Order shows ASSIGNED without active assignment"
                                ));
                        return new IdempotencyService.IdempotentOperation<>(
                                existing.getId(), HttpStatus.OK.value(), ProviderAssignmentResponse.from(existing)
                        );
                    }

                    OrderStateTransitionPolicy.validateTransition(order.getStatus(), OrderStatus.ASSIGNED);
                    if (order.getStatus() == OrderStatus.ASSIGNED) {
                        throw new ConflictException(
                                ErrorCode.ORDER_INVALID_STATE_TRANSITION,
                                "Order is already assigned; use /reassign to change the provider"
                        );
                    }

                    SelectedCandidate chosen = effectiveRequest.providerId() != null
                            ? lockAndValidateExplicitCandidate(effectiveRequest.providerId(), order, booking)
                            : lockAndSelectRankedCandidate(order, booking);

                    ProviderAvailabilityEntity provider = chosen.provider();
                    provider.setActiveAssignmentCount(provider.getActiveAssignmentCount() + 1);
                    availabilityRepository.saveAndFlush(provider);

                    ProviderAssignmentEntity assignment = new ProviderAssignmentEntity();
                    assignment.setId(UUID.randomUUID());
                    assignment.setOrderId(order.getId());
                    assignment.setProviderId(provider.getProviderId());
                    assignment.setStatus(AssignmentStatus.ASSIGNED);
                    assignment.setScore(chosen.score());
                    assignment.setDistanceKm(chosen.distanceKm());
                    assignment.setScheduledStartAt(booking.getScheduledStartAt());
                    assignment.setScheduledEndAt(booking.getScheduledEndAt());
                    assignment.setAssignedBy(actorUserId);
                    assignment.setNotes(trimToNull(effectiveRequest.notes()));
                    ProviderAssignmentEntity savedAssignment = assignmentRepository.saveAndFlush(assignment);

                    OrderStatus prevStatus = order.getStatus();
                    order.setStatus(OrderStatus.ASSIGNED);
                    order.setAssignedProviderId(provider.getProviderId());
                    orderRepository.saveAndFlush(order);

                    recordHistoryAndOutbox(order, prevStatus, provider.getProviderId(), savedAssignment.getId(),
                            "Assigned provider " + provider.getProviderId(), actorUserId);

                    return new IdempotencyService.IdempotentOperation<>(
                            savedAssignment.getId(),
                            HttpStatus.OK.value(),
                            ProviderAssignmentResponse.from(savedAssignment)
                    );
                }
        );
        return res.body();
    }

    /**
     * Locks old and new provider rows in deterministic ascending UUID order to avoid deadlocks.
     * Verifies remote employee eligibility BEFORE acquiring database transactions or row locks.
     */
    public ProviderAssignmentResponse reassignOrder(
            UUID orderId,
            ReassignProviderRequest request,
            Authentication authentication
    ) {
        UUID actorUserId = extractActorUserId(authentication);
        verifyRemoteEmployeeIfApplicable(request.targetProviderId());

        return transactionTemplate.execute(tx -> {
            OrderEntity order = orderRepository.findByIdForUpdate(orderId)
                    .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.ORDER_NOT_FOUND, "Order not found"));
            BookingEntity booking = bookingRepository.findById(order.getBookingId())
                    .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.BOOKING_NOT_FOUND, "Booking not found"));

            if (order.getStatus() != OrderStatus.ASSIGNED) {
                throw new ConflictException(
                        ErrorCode.ORDER_INVALID_STATE_TRANSITION,
                        "Only orders in ASSIGNED status can be reassigned"
                );
            }

            ProviderAssignmentEntity currentAssignment = assignmentRepository
                    .findActiveByOrderIdForUpdate(orderId, ACTIVE_STATUSES)
                    .orElseThrow(() -> new ResourceNotFoundException(
                            ErrorCode.PROVIDER_NOT_FOUND, "No active provider assignment found to reassign"
                    ));

            if (currentAssignment.getProviderId().equals(request.targetProviderId())) {
                return ProviderAssignmentResponse.from(currentAssignment);
            }

            UUID oldProviderId = currentAssignment.getProviderId();
            UUID newProviderId = request.targetProviderId();
            List<ProviderAvailabilityEntity> lockedProviders = availabilityRepository
                    .findAllByProviderIdInLockedOrderById(List.of(oldProviderId, newProviderId));

            ProviderAvailabilityEntity oldProvider = null;
            ProviderAvailabilityEntity newProvider = null;
            for (ProviderAvailabilityEntity p : lockedProviders) {
                if (oldProviderId.equals(p.getProviderId())) {
                    oldProvider = p;
                } else if (newProviderId.equals(p.getProviderId())) {
                    newProvider = p;
                }
            }
            if (newProvider == null) {
                throw new ResourceNotFoundException(ErrorCode.PROVIDER_NOT_FOUND, "Target provider not found");
            }

            validateCandidateEligibility(newProvider, order, booking);
            Double distanceKm = computeDistanceKm(newProvider, order.getServiceLatitude(), order.getServiceLongitude());
            BigDecimal score = ProviderScoringPolicy.computeScore(new ProviderScoringPolicy.CandidateInput(
                    newProvider.getProviderId(),
                    distanceKm,
                    newProvider.getServiceRadiusKm(),
                    newProvider.getActiveAssignmentCount(),
                    newProvider.getMaxConcurrentOrders(),
                    newProvider.getRating().doubleValue()
            ));

            if (oldProvider != null && oldProvider.getActiveAssignmentCount() > 0) {
                oldProvider.setActiveAssignmentCount(oldProvider.getActiveAssignmentCount() - 1);
                availabilityRepository.saveAndFlush(oldProvider);
            }
            newProvider.setActiveAssignmentCount(newProvider.getActiveAssignmentCount() + 1);
            availabilityRepository.saveAndFlush(newProvider);

            currentAssignment.setStatus(AssignmentStatus.REASSIGNED);
            assignmentRepository.saveAndFlush(currentAssignment);

            ProviderAssignmentEntity replacement = new ProviderAssignmentEntity();
            replacement.setId(UUID.randomUUID());
            replacement.setOrderId(order.getId());
            replacement.setProviderId(newProvider.getProviderId());
            replacement.setStatus(AssignmentStatus.ASSIGNED);
            replacement.setScore(score);
            replacement.setDistanceKm(distanceKm);
            replacement.setScheduledStartAt(booking.getScheduledStartAt());
            replacement.setScheduledEndAt(booking.getScheduledEndAt());
            replacement.setAssignedBy(actorUserId);
            replacement.setNotes(trimToNull(request.reason()));
            ProviderAssignmentEntity savedReplacement = assignmentRepository.saveAndFlush(replacement);

            order.setAssignedProviderId(newProvider.getProviderId());
            orderRepository.saveAndFlush(order);

            recordHistoryAndOutbox(order, OrderStatus.ASSIGNED, newProvider.getProviderId(), savedReplacement.getId(),
                    "Reassigned from " + oldProviderId + " to " + newProviderId, actorUserId);

            return ProviderAssignmentResponse.from(savedReplacement);
        });
    }

    @Transactional
    public ProviderAssignmentResponse respondToAssignment(
            UUID orderId,
            UUID assignmentId,
            ProviderAssignmentResponseDecision decision,
            Authentication authentication
    ) {
        UUID actorUserId = extractActorUserId(authentication);
        OrderEntity order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.ORDER_NOT_FOUND, "Order not found"));
        ProviderAssignmentEntity assignment = assignmentRepository.findByIdAndOrderIdForUpdate(assignmentId, orderId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.PROVIDER_NOT_FOUND, "Assignment not found"));

        if (actorUserId != null && !actorUserId.equals(assignment.getProviderId())) {
            throw new ForbiddenOperationException(
                    ErrorCode.FORBIDDEN,
                    "Only the assigned provider can accept or reject this assignment"
            );
        }
        if (assignment.getStatus() != AssignmentStatus.ASSIGNED) {
            throw new ConflictException(
                    ErrorCode.ORDER_INVALID_STATE_TRANSITION,
                    "Assignment is no longer awaiting response (status: " + assignment.getStatus() + ")"
            );
        }

        assignment.setRespondedAt(clock.instant());
        if (decision.notes() != null) {
            assignment.setNotes(trimToNull(decision.notes()));
        }

        if (Boolean.TRUE.equals(decision.accepted())) {
            assignment.setStatus(AssignmentStatus.ACCEPTED);
            return ProviderAssignmentResponse.from(assignmentRepository.saveAndFlush(assignment));
        }

        assignment.setStatus(AssignmentStatus.REJECTED);
        ProviderAssignmentEntity savedAssignment = assignmentRepository.saveAndFlush(assignment);

        availabilityRepository.findByProviderIdForUpdate(assignment.getProviderId())
                .ifPresent(provider -> {
                    if (provider.getActiveAssignmentCount() > 0) {
                        provider.setActiveAssignmentCount(provider.getActiveAssignmentCount() - 1);
                        availabilityRepository.saveAndFlush(provider);
                    }
                });

        order.setAssignedProviderId(null);
        order.setStatus(OrderStatus.CONFIRMED);
        orderRepository.saveAndFlush(order);

        String rejectReason = "Provider rejected assignment; order returned to CONFIRMED pool";
        recordStatusHistory(order.getId(), OrderStatus.ASSIGNED, OrderStatus.CONFIRMED,
                rejectReason, actorUserId);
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
                        "previousStatus", OrderStatus.ASSIGNED.name(),
                        "newStatus", OrderStatus.CONFIRMED.name(),
                        "reason", rejectReason,
                        "occurredAt", clock.instant().toString()
                )
        );
        return ProviderAssignmentResponse.from(savedAssignment);
    }

    @Transactional(readOnly = true)
    public List<ProviderAssignmentResponse> listAssignments(UUID orderId) {
        if (!orderRepository.existsById(orderId)) {
            throw new ResourceNotFoundException(ErrorCode.ORDER_NOT_FOUND, "Order not found");
        }
        return assignmentRepository.findByOrderIdOrderByCreatedAtDesc(orderId)
                .stream()
                .map(ProviderAssignmentResponse::from)
                .toList();
    }

    private SelectedCandidate lockAndValidateExplicitCandidate(
            UUID providerId,
            OrderEntity order,
            BookingEntity booking
    ) {
        ProviderAvailabilityEntity provider = availabilityRepository.findByProviderIdForUpdate(providerId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.PROVIDER_NOT_FOUND, "Provider not found"));
        validateCandidateEligibility(provider, order, booking);
        Double distanceKm = computeDistanceKm(provider, order.getServiceLatitude(), order.getServiceLongitude());
        BigDecimal score = ProviderScoringPolicy.computeScore(new ProviderScoringPolicy.CandidateInput(
                provider.getProviderId(),
                distanceKm,
                provider.getServiceRadiusKm(),
                provider.getActiveAssignmentCount(),
                provider.getMaxConcurrentOrders(),
                provider.getRating().doubleValue()
        ));
        return new SelectedCandidate(provider, score, distanceKm);
    }

    private SelectedCandidate lockAndSelectRankedCandidate(OrderEntity order, BookingEntity booking) {
        boolean hasCoords = order.getServiceLatitude() != null && order.getServiceLongitude() != null;
        double lat = hasCoords ? order.getServiceLatitude() : 0.0;
        double lon = hasCoords ? order.getServiceLongitude() : 0.0;
        Double[] box = ProviderScoringPolicy.computeBoundingBox(
                hasCoords ? lat : null, hasCoords ? lon : null, DEFAULT_SEARCH_RADIUS_KM
        );

        List<Object[]> rawCandidates = availabilityRepository.findEligibleCandidatesRaw(
                order.getServiceId(),
                hasCoords,
                lat,
                lon,
                box[0], box[1], box[2], box[3],
                booking.getScheduledStartAt(),
                booking.getScheduledEndAt(),
                PageRequest.of(0, 20)
        );
        if (rawCandidates.isEmpty()) {
            throw new ConflictException(
                    ErrorCode.NO_ELIGIBLE_PROVIDER,
                    "No eligible provider is currently available for this service, location, and schedule"
            );
        }

        List<ProviderScoringPolicy.CandidateInput> inputs = new ArrayList<>(rawCandidates.size());
        for (Object[] row : rawCandidates) {
            inputs.add(new ProviderScoringPolicy.CandidateInput(
                    toUuid(row[0]),
                    row[1] != null ? ((Number) row[1]).doubleValue() : null,
                    ((Number) row[2]).doubleValue(),
                    ((Number) row[3]).intValue(),
                    ((Number) row[4]).intValue(),
                    ((Number) row[5]).doubleValue()
            ));
        }

        List<ProviderScoringPolicy.RankedProvider> ranked = ProviderScoringPolicy.rankCandidates(inputs);
        for (ProviderScoringPolicy.RankedProvider candidate : ranked) {
            ProviderAvailabilityEntity locked = availabilityRepository.findByProviderIdForUpdate(candidate.providerId())
                    .orElse(null);
            if (locked == null || !isCurrentlyEligibleQuiet(locked, order, booking)) {
                continue;
            }
            return new SelectedCandidate(locked, candidate.score(), candidate.distanceKm());
        }

        throw new ConflictException(
                ErrorCode.NO_ELIGIBLE_PROVIDER,
                "All matching providers became unavailable concurrently; please retry assignment"
        );
    }

    private void validateCandidateEligibility(ProviderAvailabilityEntity provider, OrderEntity order, BookingEntity booking) {
        if (!provider.isAccountActive() || !provider.isAvailable()) {
            throw new ConflictException(ErrorCode.PROVIDER_UNAVAILABLE, "Selected provider is currently unavailable");
        }
        if (provider.getActiveAssignmentCount() >= provider.getMaxConcurrentOrders()) {
            throw new ConflictException(ErrorCode.PROVIDER_UNAVAILABLE, "Selected provider has reached max concurrent capacity");
        }
        if (!capabilityRepository.existsByIdProviderIdAndIdServiceId(provider.getProviderId(), order.getServiceId())) {
            throw new ValidationException("Selected provider does not support service " + order.getServiceId());
        }
        if (assignmentRepository.hasOverlappingSlot(
                provider.getProviderId(), booking.getScheduledStartAt(), booking.getScheduledEndAt())) {
            throw new ConflictException(
                    ErrorCode.PROVIDER_UNAVAILABLE,
                    "Selected provider already has an overlapping booking during this schedule window"
            );
        }
        Double distanceKm = computeDistanceKm(provider, order.getServiceLatitude(), order.getServiceLongitude());
        if (distanceKm != null && distanceKm > provider.getServiceRadiusKm()) {
            throw new ConflictException(
                    ErrorCode.PROVIDER_UNAVAILABLE,
                    "Selected provider is outside serviceable radius (" + String.format("%.2f", distanceKm) + " km)"
            );
        }
    }

    private boolean isCurrentlyEligibleQuiet(ProviderAvailabilityEntity provider, OrderEntity order, BookingEntity booking) {
        return provider.isAccountActive()
                && provider.isAvailable()
                && provider.getActiveAssignmentCount() < provider.getMaxConcurrentOrders()
                && !assignmentRepository.hasOverlappingSlot(
                provider.getProviderId(), booking.getScheduledStartAt(), booking.getScheduledEndAt()
        );
    }

    private void verifyRemoteEmployeeIfApplicable(UUID providerId) {
        availabilityRepository.findByProviderId(providerId).ifPresent(existing -> {
            if (existing.getSourceType() == ProviderSourceType.EMPLOYEE) {
                ExternalDirectoryPort.ProviderEmployeeSnapshot snapshot = externalDirectoryPort.verifyEmployeeProvider(providerId);
                if (snapshot != null && (!"ACTIVE".equalsIgnoreCase(snapshot.employmentStatus())
                        || !"ACTIVE".equalsIgnoreCase(snapshot.accountStatus()))) {
                    throw new ConflictException(
                            ErrorCode.PROVIDER_UNAVAILABLE,
                            "Employee account/employment status is inactive in Employee Service"
                    );
                }
            }
        });
    }

    private Double computeDistanceKm(ProviderAvailabilityEntity provider, Double orderLat, Double orderLon) {
        if (orderLat == null || orderLon == null || provider.getLatitude() == null || provider.getLongitude() == null) {
            return null;
        }
        double dLat = Math.toRadians(provider.getLatitude() - orderLat);
        double dLon = Math.toRadians(provider.getLongitude() - orderLon);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(orderLat)) * Math.cos(Math.toRadians(provider.getLatitude()))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return 6371.0 * c;
    }

    private void recordHistoryAndOutbox(
            OrderEntity order,
            OrderStatus prevStatus,
            UUID providerId,
            UUID assignmentId,
            String reason,
            UUID actorUserId
    ) {
        recordStatusHistory(order.getId(), prevStatus, OrderStatus.ASSIGNED, reason, actorUserId);

        Instant now = clock.instant();
        outboxPort.enqueueEvent(
                "ORDER",
                order.getId(),
                MessagingConstants.EVENT_ORDER_ASSIGNED,
                MessagingConstants.ROUTING_ORDER_ASSIGNED,
                MDC.get(SecurityConstants.MDC_TRACE_ID),
                Map.of(
                        "orderId", order.getId(),
                        "orderNumber", order.getOrderNumber(),
                        "customerId", order.getCustomerId(),
                        "assignmentId", assignmentId,
                        "providerId", providerId,
                        "occurredAt", now.toString()
                )
        );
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
                        "previousStatus", prevStatus.name(),
                        "newStatus", OrderStatus.ASSIGNED.name(),
                        "reason", reason != null ? reason : "",
                        "occurredAt", now.toString()
                )
        );
    }

    private void recordStatusHistory(UUID orderId, OrderStatus previous, OrderStatus next, String reason, UUID changedBy) {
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

    private UUID toUuid(Object value) {
        if (value == null) return null;
        if (value instanceof UUID uuid) return uuid;
        if (value instanceof byte[] bytes && bytes.length == 16) {
            ByteBuffer bb = ByteBuffer.wrap(bytes);
            return new UUID(bb.getLong(), bb.getLong());
        }
        return UUID.fromString(value.toString());
    }

    private UUID extractActorUserId(Authentication authentication) {
        if (authentication != null && authentication.getPrincipal() instanceof AuthenticatedUser user) {
            return user.userId();
        }
        return null;
    }

    private String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private record SelectedCandidate(ProviderAvailabilityEntity provider, BigDecimal score, Double distanceKm) {
    }
}
