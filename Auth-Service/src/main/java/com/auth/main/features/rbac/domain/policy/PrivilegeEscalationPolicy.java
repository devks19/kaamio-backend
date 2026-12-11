package com.auth.main.features.rbac.domain.policy;

import com.auth.main.shared.constants.SecurityConstants;
import com.auth.main.shared.exception.ErrorCode;
import com.auth.main.shared.exception.ForbiddenOperationException;

import java.util.Collection;
import java.util.Set;

/**
 * Pure domain policy preventing privilege escalation across role and permission operations.
 */
public final class PrivilegeEscalationPolicy {

    private PrivilegeEscalationPolicy() {
    }

    public static void assertCanManageRole(
            Set<String> actorRoles,
            int actorMaxHierarchy,
            boolean targetSystemRole,
            int targetHierarchyLevel
    ) {
        if (isSuperAdmin(actorRoles)) {
            return;
        }
        if (targetSystemRole) {
            throw new ForbiddenOperationException(
                    ErrorCode.SYSTEM_RESOURCE_PROTECTED,
                    "Only super administrators can modify system roles"
            );
        }
        if (targetHierarchyLevel >= actorMaxHierarchy) {
            throw new ForbiddenOperationException(
                    ErrorCode.PRIVILEGE_ESCALATION_DENIED,
                    "Cannot create or modify a role at or above your privilege level"
            );
        }
    }

    public static void assertCanAssignRole(
            Set<String> actorRoles,
            int actorMaxHierarchy,
            int targetRoleHierarchy,
            Set<String> actorPermissions,
            Collection<String> targetRolePermissions
    ) {
        if (isSuperAdmin(actorRoles)) {
            return;
        }
        if (targetRoleHierarchy >= actorMaxHierarchy) {
            throw new ForbiddenOperationException(
                    ErrorCode.PRIVILEGE_ESCALATION_DENIED,
                    "Cannot assign or revoke a role at or above your privilege level"
            );
        }
        if (!actorPermissions.containsAll(targetRolePermissions)) {
            throw new ForbiddenOperationException(
                    ErrorCode.PRIVILEGE_ESCALATION_DENIED,
                    "Cannot grant a role containing permissions you do not hold"
            );
        }
    }

    public static void assertCanGrantPermissions(
            Set<String> actorRoles,
            Set<String> actorPermissions,
            Collection<String> requestedPermissionCodes
    ) {
        if (isSuperAdmin(actorRoles)) {
            return;
        }
        if (!actorPermissions.containsAll(requestedPermissionCodes)) {
            throw new ForbiddenOperationException(
                    ErrorCode.PRIVILEGE_ESCALATION_DENIED,
                    "Cannot grant permissions you do not hold"
            );
        }
    }

    public static boolean isSuperAdmin(Set<String> actorRoles) {
        return actorRoles != null && actorRoles.contains(SecurityConstants.ROLE_SUPER_ADMIN);
    }
}
