package com.user.main.infrastructure.security;

import com.user.main.shared.constants.SecurityConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component("authz")
@RequiredArgsConstructor
public class SecurityAccessEvaluator {

    private final AuthzSnapshotService authzSnapshotService;

    public boolean isAuthenticatedUser(Authentication authentication) {
        return authentication != null
                && authentication.isAuthenticated()
                && authentication.getPrincipal() instanceof AuthenticatedUser;
    }

    public boolean hasPermission(Authentication authentication, String permissionCode) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return false;
        }
        if (!(authentication.getPrincipal() instanceof AuthenticatedUser user)) {
            return false;
        }
        AuthzSnapshotService.AuthzSnapshot snapshot = authzSnapshotService.resolveForAdminCheck(user);
        if (!snapshot.active()) {
            return false;
        }
        return snapshot.permissions().contains(permissionCode)
                || snapshot.roles().contains(SecurityConstants.ROLE_SUPER_ADMIN)
                || snapshot.roles().contains(SecurityConstants.ROLE_ADMIN);
    }

    public boolean canAccessUser(Authentication authentication, UUID targetUserId, String permissionCode) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return false;
        }
        if (authentication.getPrincipal() instanceof AuthenticatedUser user) {
            return user.userId().equals(targetUserId) || hasPermission(authentication, permissionCode);
        }
        return authentication.getAuthorities().stream()
                .anyMatch(a -> SecurityConstants.INTERNAL_SERVICE_AUTHORITY.equals(a.getAuthority()));
    }
}
