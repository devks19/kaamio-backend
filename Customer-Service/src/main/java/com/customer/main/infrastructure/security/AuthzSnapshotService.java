package com.customer.main.infrastructure.security;

import com.customer.main.infrastructure.cache.TwoLevelCacheService;
import com.customer.main.infrastructure.config.CustomerProperties;
import com.customer.main.shared.constants.CacheConstants;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.util.Set;
import java.util.UUID;

@Service
public class AuthzSnapshotService {

    private final TwoLevelCacheService cacheService;
    private final CustomerProperties customerProperties;
    private final ObjectProvider<AuthPermissionLookup> authPermissionLookupProvider;

    public AuthzSnapshotService(
            TwoLevelCacheService cacheService,
            CustomerProperties customerProperties,
            ObjectProvider<AuthPermissionLookup> authPermissionLookupProvider
    ) {
        this.cacheService = cacheService;
        this.customerProperties = customerProperties;
        this.authPermissionLookupProvider = authPermissionLookupProvider;
    }

    public AuthzSnapshot resolveForUser(AuthenticatedUser user) {
        String key = cacheKey(user.userId());
        AuthzSnapshot cached = cacheService.getIfPresent(key, AuthzSnapshot.class);
        if (cached != null) {
            return cached;
        }

        AuthPermissionLookup lookup = authPermissionLookupProvider.getIfAvailable();
        if (lookup != null && customerProperties.getClients().isEnabled()) {
            AuthzSnapshot remote = lookup.fetchAuthorities(user.userId());
            if (remote != null) {
                cacheService.put(
                        key,
                        remote,
                        customerProperties.getCache().getAuthzTtl(),
                        Math.min(15, customerProperties.getCache().getJitterSeconds())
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
