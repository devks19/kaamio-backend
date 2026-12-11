package com.notification.main.infrastructure.security;

import com.notification.main.shared.constants.SecurityConstants;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component("authz")
public class SecurityAccessEvaluator {

    private final AuthzSnapshotService authzSnapshotService;
    private ResourceOwnershipResolver notificationOwnershipResolver;

    public SecurityAccessEvaluator(AuthzSnapshotService authzSnapshotService) {
        this.authzSnapshotService = authzSnapshotService;
    }

    public void registerNotificationOwnershipResolver(ResourceOwnershipResolver resolver) {
        this.notificationOwnershipResolver = resolver;
    }

    public boolean isAuthenticatedUser(Authentication authentication) {
        return authentication != null
                && authentication.isAuthenticated()
                && authentication.getPrincipal() instanceof AuthenticatedUser;
    }

    public boolean hasPermission(Authentication authentication, String permissionCode) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return false;
        }
        if (hasInternalAuthority(authentication)) {
            return true;
        }
        if (!(authentication.getPrincipal() instanceof AuthenticatedUser user)) {
            return false;
        }
        AuthzSnapshotService.AuthzSnapshot snapshot = authzSnapshotService.resolveForUser(user);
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
        if (hasInternalAuthority(authentication)) {
            return true;
        }
        if (authentication.getPrincipal() instanceof AuthenticatedUser user) {
            if (hasPermission(authentication, permissionCode)) {
                return true;
            }
            return targetUserId != null && targetUserId.equals(user.userId());
        }
        return false;
    }

    public boolean canAccessNotification(Authentication authentication, UUID notificationId, String permissionCode) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return false;
        }
        if (hasInternalAuthority(authentication)) {
            return true;
        }
        if (authentication.getPrincipal() instanceof AuthenticatedUser user) {
            if (hasPermission(authentication, permissionCode)) {
                return true;
            }
            return notificationOwnershipResolver != null
                    && notificationOwnershipResolver.isOwnedByUser(notificationId, user.userId());
        }
        return false;
    }

    private boolean hasInternalAuthority(Authentication authentication) {
        return authentication.getAuthorities().stream()
                .anyMatch(a -> SecurityConstants.INTERNAL_SERVICE_AUTHORITY.equals(a.getAuthority()));
    }
}
