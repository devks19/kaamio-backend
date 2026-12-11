package com.employee.main.infrastructure.security;

import com.employee.main.infrastructure.cache.TwoLevelCacheService;
import com.employee.main.infrastructure.config.EmployeeProperties;
import com.employee.main.shared.constants.CacheConstants;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.util.Set;
import java.util.UUID;

/**
 * Resolves and caches user authorization snapshots from Auth Service with bounded
 * fallback to verified JWT claims when Auth Service is temporarily unreachable.
 */
@Service
public class AuthzSnapshotService {

    private final TwoLevelCacheService cacheService;
    private final EmployeeProperties employeeProperties;
    private final ObjectProvider<AuthPermissionLookup> authPermissionLookupProvider;

    public AuthzSnapshotService(
            TwoLevelCacheService cacheService,
            EmployeeProperties employeeProperties,
            ObjectProvider<AuthPermissionLookup> authPermissionLookupProvider
    ) {
        this.cacheService = cacheService;
        this.employeeProperties = employeeProperties;
        this.authPermissionLookupProvider = authPermissionLookupProvider;
    }

    public AuthzSnapshot resolveForUser(AuthenticatedUser user) {
        String key = cacheKey(user.userId());
        AuthzSnapshot cached = cacheService.getIfPresent(key, AuthzSnapshot.class);
        if (cached != null) {
            return cached;
        }

        AuthPermissionLookup lookup = authPermissionLookupProvider.getIfAvailable();
        if (lookup != null && employeeProperties.getClients().isEnabled()) {
            AuthzSnapshot remote = lookup.fetchAuthorities(user.userId());
            if (remote != null) {
                cacheService.put(
                        key,
                        remote,
                        employeeProperties.getCache().getAuthzTtl(),
                        Math.min(15, employeeProperties.getCache().getJitterSeconds())
                );
                return remote;
            }
        }
        return new AuthzSnapshot(true, user.roles(), Set.of());
    }

    public void evictUserAuthz(UUID userId) {
        cacheService.evict(cacheKey(userId));
    }

    public void evictAllAuthzCache() {
        cacheService.evictL1Prefix(CacheConstants.AUTHZ_PREFIX);
    }

    private String cacheKey(UUID userId) {
        return CacheConstants.AUTHZ_PREFIX + userId;
    }

    public interface AuthPermissionLookup {
        AuthzSnapshot fetchAuthorities(UUID userId);
    }

    public record AuthzSnapshot(
            boolean active,
            Set<String> roles,
            Set<String> permissions
    ) {
    }
}
