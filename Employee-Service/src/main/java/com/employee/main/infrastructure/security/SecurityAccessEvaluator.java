package com.employee.main.infrastructure.security;

import com.employee.main.shared.constants.SecurityConstants;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component("authz")
public class SecurityAccessEvaluator {

    private final AuthzSnapshotService authzSnapshotService;
    private EmployeeOwnershipResolver ownershipResolver;

    public SecurityAccessEvaluator(AuthzSnapshotService authzSnapshotService) {
        this.authzSnapshotService = authzSnapshotService;
    }

    public void registerOwnershipResolver(EmployeeOwnershipResolver ownershipResolver) {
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

    public boolean canAccessEmployee(Authentication authentication, UUID employeeId, String permissionCode) {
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
            return ownershipResolver != null && ownershipResolver.isEmployeeOwnedByUser(employeeId, user.userId());
        }
        return false;
    }

    public boolean canAccessDocument(
            Authentication authentication,
            UUID employeeId,
            boolean sensitiveCategory,
            String basePermission,
            String sensitivePermission
    ) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return false;
        }
        if (hasInternalAuthority(authentication)) {
            return true;
        }
        if (!(authentication.getPrincipal() instanceof AuthenticatedUser user)) {
            return false;
        }
        if (sensitiveCategory) {
            if (hasPermission(authentication, sensitivePermission)) {
                return true;
            }
            return ownershipResolver != null && ownershipResolver.isEmployeeOwnedByUser(employeeId, user.userId());
        }
        return canAccessEmployee(authentication, employeeId, basePermission);
    }

    private boolean hasInternalAuthority(Authentication authentication) {
        return authentication.getAuthorities().stream()
                .anyMatch(a -> SecurityConstants.INTERNAL_SERVICE_AUTHORITY.equals(a.getAuthority()));
    }

    @FunctionalInterface
    public interface EmployeeOwnershipResolver {
        boolean isEmployeeOwnedByUser(UUID employeeId, UUID authUserId);
    }
}
