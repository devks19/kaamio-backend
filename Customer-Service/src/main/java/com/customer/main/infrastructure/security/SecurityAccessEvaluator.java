package com.customer.main.infrastructure.security;

import com.customer.main.shared.constants.SecurityConstants;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component("authz")
public class SecurityAccessEvaluator {

    private final AuthzSnapshotService authzSnapshotService;
    private CustomerOwnershipResolver ownershipResolver;

    public SecurityAccessEvaluator(AuthzSnapshotService authzSnapshotService) {
        this.authzSnapshotService = authzSnapshotService;
    }

    public void registerOwnershipResolver(CustomerOwnershipResolver ownershipResolver) {
        this.ownershipResolver = ownershipResolver;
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

    public boolean canCreateCustomer(Authentication authentication, UUID requestedAuthUserId, boolean isGuestType) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return false;
        }
        if (hasPermission(authentication, SecurityConstants.PERMISSION_CUSTOMER_WRITE)) {
            return true;
        }
        if (!(authentication.getPrincipal() instanceof AuthenticatedUser user)) {
            return false;
        }
        if (isGuestType) {
            return false;
        }
        return requestedAuthUserId == null || requestedAuthUserId.equals(user.userId());
    }

    public boolean canAccessCustomer(Authentication authentication, UUID customerId, String permissionCode) {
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
            return ownershipResolver != null && ownershipResolver.isCustomerOwnedByUser(customerId, user.userId());
        }
        return false;
    }

    private boolean hasInternalAuthority(Authentication authentication) {
        return authentication.getAuthorities().stream()
                .anyMatch(a -> SecurityConstants.INTERNAL_SERVICE_AUTHORITY.equals(a.getAuthority()));
    }

    @FunctionalInterface
    public interface CustomerOwnershipResolver {
        boolean isCustomerOwnedByUser(UUID customerId, UUID authUserId);
    }
}
