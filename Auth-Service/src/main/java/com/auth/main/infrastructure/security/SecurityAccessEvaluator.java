package com.auth.main.infrastructure.security;

import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Central authorization policy bean used in @PreAuthorize expressions
 * so authorization rules are enforced consistently outside controllers.
 */
@Component("authz")
public class SecurityAccessEvaluator {

    public boolean isAuthenticatedUser(Authentication authentication) {
        return authentication != null
                && authentication.isAuthenticated()
                && authentication.getPrincipal() instanceof AuthenticatedUser;
    }

    public boolean hasPermission(Authentication authentication, String permissionCode) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return false;
        }
        if (authentication.getPrincipal() instanceof AuthenticatedUser user) {
            return user.hasPermission(permissionCode);
        }
        return false;
    }

    public boolean canSelfOrHasPermission(Authentication authentication, UUID targetUserId, String requiredPermission) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return false;
        }
        if (authentication.getPrincipal() instanceof AuthenticatedUser user) {
            return user.userId().equals(targetUserId) || user.hasPermission(requiredPermission);
        }
        return false;
    }

    public boolean canAccessUser(Authentication authentication, UUID targetUserId, String requiredPermission) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return false;
        }
        if (authentication.getPrincipal() instanceof AuthenticatedUser user) {
            return user.userId().equals(targetUserId) || user.hasPermission(requiredPermission);
        }
        return authentication.getAuthorities().stream()
                .anyMatch(a -> "INTERNAL_SERVICE".equals(a.getAuthority()) || requiredPermission.equals(a.getAuthority()));
    }

    public boolean canEvaluatePermissions(Authentication authentication, UUID targetUserId) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return false;
        }
        if (authentication.getAuthorities().stream().anyMatch(a -> "INTERNAL_SERVICE".equals(a.getAuthority()))) {
            return true;
        }
        return canAccessUser(authentication, targetUserId, "auth:permission:evaluate");
    }
}
