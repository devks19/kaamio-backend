package com.core.main.infrastructure.security;

import com.core.main.shared.constants.SecurityConstants;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component("authz")
public class SecurityAccessEvaluator {

    private final AuthzSnapshotService authzSnapshotService;
    private ResourceOwnershipResolver requestOwnershipResolver;
    private ResourceOwnershipResolver bookingOwnershipResolver;
    private ResourceOwnershipResolver orderOwnershipResolver;
    private ResourceOwnershipResolver paymentOwnershipResolver;

    public SecurityAccessEvaluator(AuthzSnapshotService authzSnapshotService) {
        this.authzSnapshotService = authzSnapshotService;
    }

    public void registerRequestOwnershipResolver(ResourceOwnershipResolver resolver) {
        this.requestOwnershipResolver = resolver;
    }

    public void registerBookingOwnershipResolver(ResourceOwnershipResolver resolver) {
        this.bookingOwnershipResolver = resolver;
    }

    public void registerOrderOwnershipResolver(ResourceOwnershipResolver resolver) {
        this.orderOwnershipResolver = resolver;
    }

    public void registerPaymentOwnershipResolver(ResourceOwnershipResolver resolver) {
        this.paymentOwnershipResolver = resolver;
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

    public boolean canAccessServiceRequest(Authentication authentication, UUID requestId, String permissionCode) {
        return checkOwnershipOrPermission(authentication, requestId, permissionCode, requestOwnershipResolver);
    }

    public boolean canAccessBooking(Authentication authentication, UUID bookingId, String permissionCode) {
        return checkOwnershipOrPermission(authentication, bookingId, permissionCode, bookingOwnershipResolver);
    }

    public boolean canAccessOrder(Authentication authentication, UUID orderId, String permissionCode) {
        return checkOwnershipOrPermission(authentication, orderId, permissionCode, orderOwnershipResolver);
    }

    public boolean canAccessPayment(Authentication authentication, UUID paymentId, String permissionCode) {
        return checkOwnershipOrPermission(authentication, paymentId, permissionCode, paymentOwnershipResolver);
    }

    private boolean checkOwnershipOrPermission(
            Authentication authentication,
            UUID resourceId,
            String permissionCode,
            ResourceOwnershipResolver resolver
    ) {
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
            return resolver != null && resolver.isOwnedByUser(resourceId, user.userId());
        }
        return false;
    }

    private boolean hasInternalAuthority(Authentication authentication) {
        return authentication.getAuthorities().stream()
                .anyMatch(a -> SecurityConstants.INTERNAL_SERVICE_AUTHORITY.equals(a.getAuthority()));
    }

    @FunctionalInterface
    public interface ResourceOwnershipResolver {
        boolean isOwnedByUser(UUID resourceId, UUID authUserId);
    }
}
