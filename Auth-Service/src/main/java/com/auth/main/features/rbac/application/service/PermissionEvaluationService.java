package com.auth.main.features.rbac.application.service;

import com.auth.main.features.authentication.application.port.out.UserRoleAssignmentPort;
import com.auth.main.features.authentication.domain.enums.AccountStatus;
import com.auth.main.features.authentication.infrastructure.persistence.repository.JpaAuthUserRepository;
import com.auth.main.features.rbac.api.dto.request.EvaluatePermissionsRequest;
import com.auth.main.features.rbac.api.dto.response.PermissionEvaluationResponse;
import com.auth.main.features.rbac.infrastructure.persistence.entity.RoleEntity;
import com.auth.main.features.rbac.infrastructure.persistence.entity.UserRoleEntity;
import com.auth.main.features.rbac.infrastructure.persistence.repository.JpaRoleRepository;
import com.auth.main.features.rbac.infrastructure.persistence.repository.JpaUserRoleRepository;
import com.auth.main.infrastructure.cache.TwoLevelCacheService;
import com.auth.main.infrastructure.config.AuthProperties;
import com.auth.main.infrastructure.security.UserSecurityContextResolver;
import com.auth.main.shared.constants.CacheConstants;
import com.auth.main.shared.exception.ErrorCode;
import com.auth.main.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class PermissionEvaluationService implements UserSecurityContextResolver, UserRoleAssignmentPort {

    private final TwoLevelCacheService cacheService;
    private final JpaAuthUserRepository userRepository;
    private final JpaRoleRepository roleRepository;
    private final JpaUserRoleRepository userRoleRepository;
    private final AuthProperties authProperties;
    private final Clock clock;

    @Override
    @Transactional(readOnly = true)
    public ResolvedSecuritySnapshot resolveActiveUserSnapshot(UUID userId) {
        return cacheService.getOrLoad(
                cacheKey(userId),
                ResolvedSecuritySnapshot.class,
                authProperties.getCache().getPermissionTtl(),
                authProperties.getCache().getPermissionJitterSeconds(),
                () -> loadSnapshotFromDatabase(userId)
        );
    }

    @Override
    @Transactional
    public void assignDefaultRole(UUID userId, String roleName) {
        RoleEntity role = roleRepository.findByNameIgnoreCase(roleName)
                .orElseThrow(() -> new ResourceNotFoundException(
                        ErrorCode.ROLE_NOT_FOUND,
                        "Default role not found: " + roleName
                ));

        UserRoleEntity entity = new UserRoleEntity();
        entity.setId(new UserRoleEntity.UserRoleId(userId, role.getId()));
        entity.setAssignedBy(userId);
        entity.setAssignedAt(clock.instant());
        userRoleRepository.save(entity);
        evictUserCache(userId);
    }

    @Override
    @Transactional(readOnly = true)
    public UserAuthoritiesSnapshot loadActiveAuthorities(UUID userId) {
        ResolvedSecuritySnapshot snapshot = resolveActiveUserSnapshot(userId);
        return new UserAuthoritiesSnapshot(snapshot.roles(), snapshot.permissions(), snapshot.maxHierarchyLevel());
    }

    @Transactional(readOnly = true)
    public PermissionEvaluationResponse evaluate(EvaluatePermissionsRequest request) {
        if (!userRepository.existsById(request.userId())) {
            throw new ResourceNotFoundException(ErrorCode.USER_NOT_FOUND, "User account not found");
        }

        ResolvedSecuritySnapshot snapshot = resolveActiveUserSnapshot(request.userId());
        if (!snapshot.active()) {
            return new PermissionEvaluationResponse(
                    request.userId(),
                    false,
                    false,
                    Set.of(),
                    Set.of()
            );
        }

        boolean allowed = matchesCriteria(
                snapshot,
                request.requiredPermissions(),
                request.requiredRoles(),
                request.requireAll()
        );
        return new PermissionEvaluationResponse(
                request.userId(),
                true,
                allowed,
                snapshot.roles(),
                snapshot.permissions()
        );
    }

    public void evictUserCache(UUID userId) {
        cacheService.evict(cacheKey(userId));
    }

    public void evictUsersCache(Collection<UUID> userIds) {
        if (userIds == null || userIds.isEmpty()) {
            return;
        }
        List<String> keys = new ArrayList<>(userIds.size());
        for (UUID userId : userIds) {
            keys.add(cacheKey(userId));
        }
        cacheService.evictAll(keys);
    }

    private ResolvedSecuritySnapshot loadSnapshotFromDatabase(UUID userId) {
        AccountStatus status = userRepository.findStatusById(userId).orElse(null);
        if (status == null || status != AccountStatus.ACTIVE) {
            return new ResolvedSecuritySnapshot(false, Set.of(), Set.of(), 0);
        }

        List<JpaUserRoleRepository.EffectiveAuthorityRow> rows =
                userRoleRepository.findEffectiveAuthoritiesByUserId(userId);

        Set<String> roles = new LinkedHashSet<>();
        Set<String> permissions = new LinkedHashSet<>();
        int maxHierarchy = 0;

        for (JpaUserRoleRepository.EffectiveAuthorityRow row : rows) {
            roles.add(row.getRoleName());
            if (row.getHierarchyLevel() > maxHierarchy) {
                maxHierarchy = row.getHierarchyLevel();
            }
            if (row.getPermissionCode() != null) {
                permissions.add(row.getPermissionCode());
            }
        }

        return new ResolvedSecuritySnapshot(true, Set.copyOf(roles), Set.copyOf(permissions), maxHierarchy);
    }

    private boolean matchesCriteria(
            ResolvedSecuritySnapshot snapshot,
            Set<String> requiredPermissions,
            Set<String> requiredRoles,
            boolean requireAll
    ) {
        boolean hasPermCriteria = requiredPermissions != null && !requiredPermissions.isEmpty();
        boolean hasRoleCriteria = requiredRoles != null && !requiredRoles.isEmpty();
        if (!hasPermCriteria && !hasRoleCriteria) {
            return true;
        }

        if (requireAll) {
            boolean permsOk = !hasPermCriteria || snapshot.permissions().containsAll(requiredPermissions);
            boolean rolesOk = !hasRoleCriteria || snapshot.roles().containsAll(requiredRoles);
            return permsOk && rolesOk;
        }

        if (hasPermCriteria) {
            for (String perm : requiredPermissions) {
                if (snapshot.permissions().contains(perm)) {
                    return true;
                }
            }
        }
        if (hasRoleCriteria) {
            for (String role : requiredRoles) {
                if (snapshot.roles().contains(role)) {
                    return true;
                }
            }
        }
        return false;
    }

    private String cacheKey(UUID userId) {
        return CacheConstants.USER_PERMS_PREFIX + userId;
    }
}
