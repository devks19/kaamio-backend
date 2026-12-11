package com.employee.main.features.employee.domain.policy;

import com.employee.main.features.employee.domain.enums.AccountLifecycleState;
import com.employee.main.features.employee.domain.enums.EmploymentStatus;
import com.employee.main.shared.exception.ConflictException;
import com.employee.main.shared.exception.ErrorCode;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Pure domain invariants governing employment lifecycle transitions, manager eligibility,
 * and acyclic reporting hierarchy validation.
 */
public final class EmploymentPolicy {

    private static final Map<EmploymentStatus, Set<EmploymentStatus>> ALLOWED_TRANSITIONS = createTransitions();

    private EmploymentPolicy() {
    }

    private static Map<EmploymentStatus, Set<EmploymentStatus>> createTransitions() {
        Map<EmploymentStatus, Set<EmploymentStatus>> map = new EnumMap<>(EmploymentStatus.class);
        map.put(EmploymentStatus.ONBOARDING, EnumSet.of(
                EmploymentStatus.ACTIVE,
                EmploymentStatus.TERMINATED,
                EmploymentStatus.RESIGNED
        ));
        map.put(EmploymentStatus.ACTIVE, EnumSet.of(
                EmploymentStatus.ON_LEAVE,
                EmploymentStatus.SUSPENDED,
                EmploymentStatus.TERMINATED,
                EmploymentStatus.RESIGNED
        ));
        map.put(EmploymentStatus.ON_LEAVE, EnumSet.of(
                EmploymentStatus.ACTIVE,
                EmploymentStatus.SUSPENDED,
                EmploymentStatus.TERMINATED,
                EmploymentStatus.RESIGNED
        ));
        map.put(EmploymentStatus.SUSPENDED, EnumSet.of(
                EmploymentStatus.ACTIVE,
                EmploymentStatus.TERMINATED,
                EmploymentStatus.RESIGNED
        ));
        map.put(EmploymentStatus.TERMINATED, EnumSet.noneOf(EmploymentStatus.class));
        map.put(EmploymentStatus.RESIGNED, EnumSet.noneOf(EmploymentStatus.class));
        return map;
    }

    public static void validateStatusTransition(EmploymentStatus current, EmploymentStatus target) {
        if (current == target) {
            return;
        }
        Set<EmploymentStatus> allowed = ALLOWED_TRANSITIONS.getOrDefault(current, Set.of());
        if (!allowed.contains(target)) {
            throw new ConflictException(
                    ErrorCode.INVALID_EMPLOYMENT_STATE,
                    "Cannot transition employment status from " + current + " to " + target
            );
        }
    }

    public static void validateManagerEligibility(
            UUID employeeId,
            UUID managerId,
            EmploymentStatus managerStatus,
            AccountLifecycleState managerAccountStatus
    ) {
        if (managerId == null) {
            return;
        }
        if (employeeId != null && employeeId.equals(managerId)) {
            throw new ConflictException(
                    ErrorCode.INVALID_MANAGER_ASSIGNMENT,
                    "An employee cannot report to themselves"
            );
        }
        if (managerStatus != EmploymentStatus.ACTIVE && managerStatus != EmploymentStatus.ON_LEAVE) {
            throw new ConflictException(
                    ErrorCode.INVALID_MANAGER_ASSIGNMENT,
                    "Selected manager must have ACTIVE or ON_LEAVE employment status"
            );
        }
        if (managerAccountStatus == AccountLifecycleState.SUSPENDED
                || managerAccountStatus == AccountLifecycleState.DEACTIVATED
                || managerAccountStatus == AccountLifecycleState.DELETED) {
            throw new ConflictException(
                    ErrorCode.INVALID_MANAGER_ASSIGNMENT,
                    "Selected manager's authentication account is not active"
            );
        }
    }

    public static void validateNoCircularReporting(UUID employeeId, Set<UUID> managerAncestorIds) {
        if (employeeId != null && managerAncestorIds != null && managerAncestorIds.contains(employeeId)) {
            throw new ConflictException(
                    ErrorCode.CIRCULAR_REPORTING_DETECTED,
                    "Manager assignment would create a circular reporting relationship"
            );
        }
    }
}
