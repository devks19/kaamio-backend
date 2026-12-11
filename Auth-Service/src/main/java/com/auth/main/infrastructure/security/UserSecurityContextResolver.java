package com.auth.main.infrastructure.security;

import java.util.Set;
import java.util.UUID;

public interface UserSecurityContextResolver {

    ResolvedSecuritySnapshot resolveActiveUserSnapshot(UUID userId);

    record ResolvedSecuritySnapshot(
            boolean active,
            Set<String> roles,
            Set<String> permissions,
            int maxHierarchyLevel
    ) {
    }
}
