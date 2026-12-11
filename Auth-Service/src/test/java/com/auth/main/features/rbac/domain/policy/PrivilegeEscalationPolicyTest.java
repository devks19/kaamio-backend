package com.auth.main.features.rbac.domain.policy;

import com.auth.main.shared.constants.SecurityConstants;
import com.auth.main.shared.exception.ErrorCode;
import com.auth.main.shared.exception.ForbiddenOperationException;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PrivilegeEscalationPolicyTest {

    @Test
    void superAdminCanManageSystemAndHighHierarchyRoles() {
        assertDoesNotThrow(() -> PrivilegeEscalationPolicy.assertCanManageRole(
                Set.of(SecurityConstants.ROLE_SUPER_ADMIN), 100, true, 100
        ));
        assertDoesNotThrow(() -> PrivilegeEscalationPolicy.assertCanAssignRole(
                Set.of(SecurityConstants.ROLE_SUPER_ADMIN), 100, 100, Set.of(), Set.of("auth:permission:write")
        ));
    }

    @Test
    void nonSuperAdminCannotModifySystemRoleOrEqualHierarchyRole() {
        ForbiddenOperationException sysEx = assertThrows(
                ForbiddenOperationException.class,
                () -> PrivilegeEscalationPolicy.assertCanManageRole(Set.of("ROLE_ADMIN"), 80, true, 10)
        );
        assertEquals(ErrorCode.SYSTEM_RESOURCE_PROTECTED, sysEx.getErrorCode());

        ForbiddenOperationException hierarchyEx = assertThrows(
                ForbiddenOperationException.class,
                () -> PrivilegeEscalationPolicy.assertCanManageRole(Set.of("ROLE_ADMIN"), 80, false, 80)
        );
        assertEquals(ErrorCode.PRIVILEGE_ESCALATION_DENIED, hierarchyEx.getErrorCode());
    }

    @Test
    void adminCannotGrantPermissionsTheyDoNotHold() {
        ForbiddenOperationException ex = assertThrows(
                ForbiddenOperationException.class,
                () -> PrivilegeEscalationPolicy.assertCanGrantPermissions(
                        Set.of("ROLE_ADMIN"),
                        Set.of("auth:role:read", "auth:role:write"),
                        Set.of("auth:role:read", "auth:permission:write")
                )
        );
        assertEquals(ErrorCode.PRIVILEGE_ESCALATION_DENIED, ex.getErrorCode());
    }
}
