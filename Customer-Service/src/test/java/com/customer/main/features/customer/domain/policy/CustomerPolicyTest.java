package com.customer.main.features.customer.domain.policy;

import com.customer.main.features.customer.domain.enums.CustomerStatus;
import com.customer.main.shared.exception.ConflictException;
import com.customer.main.shared.exception.ErrorCode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CustomerPolicyTest {

    @Test
    void validatesCustomerStatusTransitions() {
        assertThatCode(() -> CustomerPolicy.validateStatusTransition(CustomerStatus.PROSPECT, CustomerStatus.ACTIVE))
                .doesNotThrowAnyException();
        assertThatCode(() -> CustomerPolicy.validateStatusTransition(CustomerStatus.ACTIVE, CustomerStatus.SUSPENDED))
                .doesNotThrowAnyException();
        assertThatCode(() -> CustomerPolicy.validateStatusTransition(CustomerStatus.INACTIVE, CustomerStatus.ACTIVE))
                .doesNotThrowAnyException();

        assertThatThrownBy(() -> CustomerPolicy.validateStatusTransition(CustomerStatus.INACTIVE, CustomerStatus.SUSPENDED))
                .isInstanceOf(ConflictException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_CUSTOMER_STATE);

        assertThatThrownBy(() -> CustomerPolicy.validateStatusTransition(CustomerStatus.ACTIVE, CustomerStatus.PROSPECT))
                .isInstanceOf(ConflictException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_CUSTOMER_STATE);
    }

    @Test
    void evaluatesProfileCompletionRules() {
        assertThat(CustomerPolicy.isProfileComplete("Ravi Kumar", "ravi@kaamio.test", null, true)).isTrue();
        assertThat(CustomerPolicy.isProfileComplete("Ravi Kumar", null, "+919876543210", true)).isTrue();
        assertThat(CustomerPolicy.isProfileComplete("Ravi Kumar", "ravi@kaamio.test", null, false)).isFalse();
        assertThat(CustomerPolicy.isProfileComplete("Ravi Kumar", null, null, true)).isFalse();
        assertThat(CustomerPolicy.isProfileComplete(" ", "ravi@kaamio.test", null, true)).isFalse();
    }
}
