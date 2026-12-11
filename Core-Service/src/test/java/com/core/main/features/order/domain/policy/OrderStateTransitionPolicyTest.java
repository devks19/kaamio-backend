package com.core.main.features.order.domain.policy;

import com.core.main.features.order.domain.enums.OrderStatus;
import com.core.main.shared.exception.ConflictException;
import com.core.main.shared.exception.ErrorCode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrderStateTransitionPolicyTest {

    @Test
    void allowsExpectedLifecycleAndBlocksIrreversibleTerminalTransitions() {
        assertThatCode(() -> OrderStateTransitionPolicy.validateTransition(OrderStatus.REQUESTED, OrderStatus.CONFIRMED)).doesNotThrowAnyException();
        assertThatCode(() -> OrderStateTransitionPolicy.validateTransition(OrderStatus.CONFIRMED, OrderStatus.ASSIGNED)).doesNotThrowAnyException();
        assertThatCode(() -> OrderStateTransitionPolicy.validateTransition(OrderStatus.ASSIGNED, OrderStatus.IN_PROGRESS)).doesNotThrowAnyException();
        assertThatCode(() -> OrderStateTransitionPolicy.validateTransition(OrderStatus.IN_PROGRESS, OrderStatus.COMPLETED)).doesNotThrowAnyException();

        assertThatThrownBy(() -> OrderStateTransitionPolicy.validateTransition(OrderStatus.CANCELLED, OrderStatus.CONFIRMED))
                .isInstanceOf(ConflictException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.ORDER_INVALID_STATE_TRANSITION);

        assertThatThrownBy(() -> OrderStateTransitionPolicy.validateTransition(OrderStatus.COMPLETED, OrderStatus.CANCELLED))
                .isInstanceOf(ConflictException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.ORDER_INVALID_STATE_TRANSITION);

        assertThatThrownBy(() -> OrderStateTransitionPolicy.validateCancellable(OrderStatus.IN_PROGRESS, false))
                .isInstanceOf(ConflictException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.ORDER_INVALID_STATE_TRANSITION);
    }
}
