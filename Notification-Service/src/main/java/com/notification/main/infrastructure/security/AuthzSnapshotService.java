package com.notification.main.infrastructure.security;

import com.notification.main.infrastructure.cache.TwoLevelCacheService;
import com.notification.main.infrastructure.config.NotificationProperties;
import com.notification.main.shared.constants.CacheConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AuthzSnapshotService {

    private final TwoLevelCacheService cacheService;
    private final NotificationProperties properties;
    private final AuthPermissionLookup permissionLookup;

    public AuthzSnapshot resolveForUser(AuthenticatedUser user) {
        String key = CacheConstants.AUTHZ_PREFIX + user.userId();
        return cacheService.getOrLoad(
                key,
                AuthzSnapshot.class,
                properties.getCache().getAuthzTtl(),
                0,
                () -> {
                    AuthzSnapshot remote = permissionLookup.fetchAuthorities(user.userId());
                    if (remote != null) {
                        return remote;
                    }
                    return new AuthzSnapshot(true, user.roles() != null ? user.roles() : Set.of(), Set.of());
                }
        );
    }

    public void evictUserAuthz(UUID userId) {
        if (userId != null) {
            cacheService.evict(CacheConstants.AUTHZ_PREFIX + userId);
        }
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
