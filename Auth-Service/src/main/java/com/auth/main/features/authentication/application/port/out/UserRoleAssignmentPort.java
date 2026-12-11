package com.auth.main.features.authentication.application.port.out;

import java.util.Set;
import java.util.UUID;

public interface UserRoleAssignmentPort {

    void assignDefaultRole(UUID userId, String roleName);

    UserAuthoritiesSnapshot loadActiveAuthorities(UUID userId);

    record UserAuthoritiesSnapshot(
            Set<String> roles,
            Set<String> permissions,
            int maxHierarchyLevel
    ) {
    }
}
