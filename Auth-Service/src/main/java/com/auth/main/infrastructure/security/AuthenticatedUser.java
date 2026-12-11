package com.auth.main.infrastructure.security;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;

public record AuthenticatedUser(
        UUID userId,
        String email,
        String jti,
        Set<String> roles,
        Set<String> permissions,
        int maxHierarchyLevel
) {
    public boolean hasPermission(String permissionCode) {
        return permissions.contains(permissionCode);
    }

    public boolean hasAnyRole(Collection<String> targetRoles) {
        for (String role : targetRoles) {
            if (roles.contains(role)) {
                return true;
            }
        }
        return false;
    }
}
