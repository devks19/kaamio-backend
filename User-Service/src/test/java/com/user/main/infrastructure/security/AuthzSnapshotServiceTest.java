package com.user.main.infrastructure.security;

import com.user.main.infrastructure.cache.TwoLevelCacheService;
import com.user.main.infrastructure.config.UserProperties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuthzSnapshotServiceTest {

    @SuppressWarnings("unchecked")
    @Test
    void cachesAuthPermissionLookupAndEnforcesInactiveOrMissingPermissions() {
        ObjectProvider<StringRedisTemplate> redisProvider = mock(ObjectProvider.class);
        when(redisProvider.getIfAvailable()).thenReturn(null);
        TwoLevelCacheService cacheService = new TwoLevelCacheService(new UserProperties(), redisProvider, new ObjectMapper());

        UserProperties props = new UserProperties();
        props.getAuthClient().setEnabled(true);

        AuthzSnapshotService.AuthPermissionLookup lookup = mock(AuthzSnapshotService.AuthPermissionLookup.class);
        ObjectProvider<AuthzSnapshotService.AuthPermissionLookup> lookupProvider = mock(ObjectProvider.class);
        when(lookupProvider.getIfAvailable()).thenReturn(lookup);

        AuthzSnapshotService authzService = new AuthzSnapshotService(cacheService, props, lookupProvider);
        SecurityAccessEvaluator evaluator = new SecurityAccessEvaluator(authzService);

        UUID supportUserId = UUID.randomUUID();
        AuthenticatedUser supportUser = new AuthenticatedUser(
                supportUserId, "support@kaamio.test", "jti-1", Set.of("ROLE_SUPPORT")
        );
        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
                supportUser, null, List.of(new SimpleGrantedAuthority("ROLE_SUPPORT"))
        );

        when(lookup.fetchAuthorities(supportUserId)).thenReturn(
                new AuthzSnapshotService.AuthzSnapshot(true, Set.of("ROLE_SUPPORT"), Set.of("user:profile:read"))
        );

        assertTrue(evaluator.hasPermission(auth, "user:profile:read"));
        assertFalse(evaluator.hasPermission(auth, "user:profile:write"));
        // Second call hits cache (lookup invoked only once)
        assertTrue(evaluator.hasPermission(auth, "user:profile:read"));
        verify(lookup, times(1)).fetchAuthorities(supportUserId);

        // Evicting cache forces re-check (e.g., after suspension in Auth-Service)
        authzService.evictUserAuthz(supportUserId);
        when(lookup.fetchAuthorities(supportUserId)).thenReturn(
                new AuthzSnapshotService.AuthzSnapshot(false, Set.of(), Set.of())
        );
        assertFalse(evaluator.hasPermission(auth, "user:profile:read"));
        verify(lookup, times(2)).fetchAuthorities(supportUserId);
    }
}
