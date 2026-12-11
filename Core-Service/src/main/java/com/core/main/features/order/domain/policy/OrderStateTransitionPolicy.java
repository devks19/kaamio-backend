package com.core.main.features.order.domain.policy;

import com.core.main.features.order.domain.enums.OrderStatus;
import com.core.main.shared.exception.ConflictException;
import com.core.main.shared.exception.ErrorCode;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Authoritative centralized state machine governing order lifecycle transitions.
 */
public final class OrderStateTransitionPolicy {

    private static final Map<OrderStatus, Set<OrderStatus>> ALLOWED_TRANSITIONS = buildTransitions();

    private OrderStateTransitionPolicy() {
    }

    private static Map<OrderStatus, Set<OrderStatus>> buildTransitions() {
        Map<OrderStatus, Set<OrderStatus>> map = new EnumMap<>(OrderStatus.class);
        map.put(OrderStatus.DRAFT, EnumSet.of(
                OrderStatus.REQUESTED,
                OrderStatus.CANCELLED
        ));
        map.put(OrderStatus.REQUESTED, EnumSet.of(
                OrderStatus.CONFIRMED,
                OrderStatus.CANCELLED,
                OrderStatus.REJECTED,
                OrderStatus.EXPIRED,
                OrderStatus.FAILED
        ));
        map.put(OrderStatus.CONFIRMED, EnumSet.of(
                OrderStatus.ASSIGNED,
                OrderStatus.CANCELLED,
                OrderStatus.REJECTED,
                OrderStatus.EXPIRED,
                OrderStatus.FAILED
        ));
        map.put(OrderStatus.ASSIGNED, EnumSet.of(
                OrderStatus.ASSIGNED,
                OrderStatus.IN_PROGRESS,
                OrderStatus.CANCELLED,
                OrderStatus.REJECTED,
                OrderStatus.FAILED
        ));
        map.put(OrderStatus.IN_PROGRESS, EnumSet.of(
                OrderStatus.COMPLETED,
                OrderStatus.CANCELLED,
                OrderStatus.FAILED
        ));
        map.put(OrderStatus.COMPLETED, EnumSet.noneOf(OrderStatus.class));
        map.put(OrderStatus.CANCELLED, EnumSet.noneOf(OrderStatus.class));
        map.put(OrderStatus.REJECTED, EnumSet.noneOf(OrderStatus.class));
        map.put(OrderStatus.EXPIRED, EnumSet.noneOf(OrderStatus.class));
        map.put(OrderStatus.FAILED, EnumSet.noneOf(OrderStatus.class));
        return map;
    }

    public static void validateTransition(OrderStatus current, OrderStatus target) {
        if (current == null || target == null) {
            throw new ConflictException(ErrorCode.ORDER_INVALID_STATE_TRANSITION, "Order status cannot be null");
        }
        Set<OrderStatus> allowed = ALLOWED_TRANSITIONS.getOrDefault(current, Set.of());
        if (!allowed.contains(target)) {
            throw new ConflictException(
                    ErrorCode.ORDER_INVALID_STATE_TRANSITION,
                    "Cannot transition order from " + current + " to " + target
            );
        }
    }

    public static void validateCancellable(OrderStatus current, boolean privilegedActor) {
        if (current == OrderStatus.IN_PROGRESS && !privilegedActor) {
            throw new ConflictException(
                    ErrorCode.ORDER_INVALID_STATE_TRANSITION,
                    "In-progress orders can only be cancelled by authorized operations staff"
            );
        }
        validateTransition(current, OrderStatus.CANCELLED);
    }

    public static boolean isTerminal(OrderStatus status) {
        return status == OrderStatus.COMPLETED
                || status == OrderStatus.CANCELLED
                || status == OrderStatus.REJECTED
                || status == OrderStatus.EXPIRED
                || status == OrderStatus.FAILED;
    }
}
