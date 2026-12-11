package com.notification.main.features.notification.domain.policy;

import com.notification.main.features.notification.domain.enums.DeliveryStatus;
import com.notification.main.shared.exception.ConflictException;
import com.notification.main.shared.exception.ErrorCode;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Authoritative state machine for notification delivery lifecycles.
 * Distinguishes provider acceptance, transmission, and confirmed delivery.
 */
public final class DeliveryStateTransitionPolicy {

    private static final Map<DeliveryStatus, Set<DeliveryStatus>> ALLOWED = buildTransitions();

    private DeliveryStateTransitionPolicy() {
    }

    private static Map<DeliveryStatus, Set<DeliveryStatus>> buildTransitions() {
        Map<DeliveryStatus, Set<DeliveryStatus>> map = new EnumMap<>(DeliveryStatus.class);
        map.put(DeliveryStatus.PENDING, EnumSet.of(
                DeliveryStatus.PROCESSING,
                DeliveryStatus.CANCELLED,
                DeliveryStatus.EXPIRED
        ));
        map.put(DeliveryStatus.RETRY_SCHEDULED, EnumSet.of(
                DeliveryStatus.PROCESSING,
                DeliveryStatus.CANCELLED,
                DeliveryStatus.EXPIRED
        ));
        map.put(DeliveryStatus.PROCESSING, EnumSet.of(
                DeliveryStatus.ACCEPTED,
                DeliveryStatus.SENT,
                DeliveryStatus.DELIVERED,
                DeliveryStatus.RETRY_SCHEDULED,
                DeliveryStatus.FAILED,
                DeliveryStatus.EXPIRED,
                DeliveryStatus.CANCELLED,
                DeliveryStatus.UNKNOWN
        ));
        map.put(DeliveryStatus.ACCEPTED, EnumSet.of(
                DeliveryStatus.SENT,
                DeliveryStatus.DELIVERED,
                DeliveryStatus.FAILED,
                DeliveryStatus.UNKNOWN
        ));
        map.put(DeliveryStatus.SENT, EnumSet.of(
                DeliveryStatus.DELIVERED,
                DeliveryStatus.FAILED,
                DeliveryStatus.UNKNOWN
        ));
        map.put(DeliveryStatus.UNKNOWN, EnumSet.of(
                DeliveryStatus.PROCESSING,
                DeliveryStatus.ACCEPTED,
                DeliveryStatus.SENT,
                DeliveryStatus.DELIVERED,
                DeliveryStatus.RETRY_SCHEDULED,
                DeliveryStatus.FAILED
        ));
        map.put(DeliveryStatus.DELIVERED, EnumSet.noneOf(DeliveryStatus.class));
        map.put(DeliveryStatus.FAILED, EnumSet.of(DeliveryStatus.PENDING, DeliveryStatus.RETRY_SCHEDULED));
        map.put(DeliveryStatus.EXPIRED, EnumSet.noneOf(DeliveryStatus.class));
        map.put(DeliveryStatus.CANCELLED, EnumSet.noneOf(DeliveryStatus.class));
        return map;
    }

    public static void validateTransition(DeliveryStatus current, DeliveryStatus target) {
        if (current == null || target == null) {
            throw new ConflictException(ErrorCode.INVALID_STATE_TRANSITION, "Delivery status cannot be null");
        }
        Set<DeliveryStatus> allowed = ALLOWED.getOrDefault(current, Set.of());
        if (!allowed.contains(target)) {
            throw new ConflictException(
                    ErrorCode.INVALID_STATE_TRANSITION,
                    "Cannot transition notification from " + current + " to " + target
            );
        }
    }

    public static void validateOperatorManualRetry(DeliveryStatus current) {
        if (current != DeliveryStatus.FAILED
                && current != DeliveryStatus.UNKNOWN
                && current != DeliveryStatus.RETRY_SCHEDULED) {
            throw new ConflictException(
                    ErrorCode.INVALID_STATE_TRANSITION,
                    "Only FAILED, UNKNOWN, or RETRY_SCHEDULED notifications can be manually retried (current: " + current + ")"
            );
        }
    }

    public static boolean isTerminal(DeliveryStatus status) {
        return status == DeliveryStatus.DELIVERED
                || status == DeliveryStatus.FAILED
                || status == DeliveryStatus.EXPIRED
                || status == DeliveryStatus.CANCELLED;
    }

    public static boolean isCancellable(DeliveryStatus status) {
        return status == DeliveryStatus.PENDING || status == DeliveryStatus.RETRY_SCHEDULED;
    }
}
