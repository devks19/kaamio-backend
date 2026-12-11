package com.employee.main.features.employee.domain.policy;

import com.employee.main.features.employee.domain.enums.AccountLifecycleState;
import com.employee.main.features.employee.domain.enums.EmploymentStatus;
import com.employee.main.shared.exception.ConflictException;
import com.employee.main.shared.exception.ErrorCode;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EmploymentPolicyTest {

    @Test
    void validatesAllowedAndDisallowedStatusTransitions() {
        assertThatCode(() -> EmploymentPolicy.validateStatusTransition(EmploymentStatus.ONBOARDING, EmploymentStatus.ACTIVE))
                .doesNotThrowAnyException();
        assertThatCode(() -> EmploymentPolicy.validateStatusTransition(EmploymentStatus.ACTIVE, EmploymentStatus.TERMINATED))
                .doesNotThrowAnyException();
        assertThatCode(() -> EmploymentPolicy.validateStatusTransition(EmploymentStatus.TERMINATED, EmploymentStatus.TERMINATED))
                .doesNotThrowAnyException();

        assertThatThrownBy(() -> EmploymentPolicy.validateStatusTransition(EmploymentStatus.TERMINATED, EmploymentStatus.ACTIVE))
                .isInstanceOf(ConflictException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_EMPLOYMENT_STATE);

        assertThatThrownBy(() -> EmploymentPolicy.validateStatusTransition(EmploymentStatus.RESIGNED, EmploymentStatus.ON_LEAVE))
                .isInstanceOf(ConflictException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_EMPLOYMENT_STATE);
    }

    @Test
    void rejectsSelfIneligibleAndCircularManagerAssignments() {
        UUID empId = UUID.randomUUID();
        UUID mgrId = UUID.randomUUID();

        assertThatCode(() -> EmploymentPolicy.validateManagerEligibility(
                empId, mgrId, EmploymentStatus.ACTIVE, AccountLifecycleState.ACTIVE
        )).doesNotThrowAnyException();

        assertThatThrownBy(() -> EmploymentPolicy.validateManagerEligibility(
                empId, empId, EmploymentStatus.ACTIVE, AccountLifecycleState.ACTIVE
        )).isInstanceOf(ConflictException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_MANAGER_ASSIGNMENT);

        assertThatThrownBy(() -> EmploymentPolicy.validateManagerEligibility(
                empId, mgrId, EmploymentStatus.TERMINATED, AccountLifecycleState.ACTIVE
        )).isInstanceOf(ConflictException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_MANAGER_ASSIGNMENT);

        assertThatThrownBy(() -> EmploymentPolicy.validateManagerEligibility(
                empId, mgrId, EmploymentStatus.ACTIVE, AccountLifecycleState.SUSPENDED
        )).isInstanceOf(ConflictException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_MANAGER_ASSIGNMENT);

        assertThatThrownBy(() -> EmploymentPolicy.validateNoCircularReporting(empId, Set.of(mgrId, empId)))
                .isInstanceOf(ConflictException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.CIRCULAR_REPORTING_DETECTED);
    }
}
