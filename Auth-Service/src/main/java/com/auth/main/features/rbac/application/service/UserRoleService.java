package com.auth.main.features.rbac.application.service;

import com.auth.main.features.authentication.infrastructure.persistence.repository.JpaAuthUserRepository;
import com.auth.main.features.rbac.api.dto.request.ReplaceUserRolesRequest;
import com.auth.main.features.rbac.api.dto.response.UserRolesResponse;
import com.auth.main.features.rbac.domain.policy.PrivilegeEscalationPolicy;
import com.auth.main.features.rbac.infrastructure.persistence.entity.RoleEntity;
import com.auth.main.features.rbac.infrastructure.persistence.entity.UserRoleEntity;
import com.auth.main.features.rbac.infrastructure.persistence.repository.JpaRolePermissionRepository;
import com.auth.main.features.rbac.infrastructure.persistence.repository.JpaRoleRepository;
import com.auth.main.features.rbac.infrastructure.persistence.repository.JpaUserRoleRepository;
import com.auth.main.infrastructure.messaging.OutboxService;
import com.auth.main.infrastructure.security.AuthenticatedUser;
import com.auth.main.infrastructure.security.UserSecurityContextResolver;
import com.auth.main.shared.constants.MessagingConstants;
import com.auth.main.shared.exception.ErrorCode;
import com.auth.main.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class UserRoleService {

    private final JpaAuthUserRepository userRepository;
    private final JpaRoleRepository roleRepository;
    private final JpaRolePermissionRepository rolePermissionRepository;
    private final JpaUserRoleRepository userRoleRepository;
    private final PermissionEvaluationService permissionEvaluationService;
    private final OutboxService outboxService;
    private final Clock clock;

    @Transactional(readOnly = true)
    public UserRolesResponse getUserRoles(UUID userId) {
        ensureUserExists(userId);
        return buildUserRolesResponse(userId);
    }

    @Transactional
    public UserRolesResponse replaceUserRoles(
            UUID userId,
            ReplaceUserRolesRequest request,
            AuthenticatedUser actor
    ) {
        lockUserOrThrow(userId);

        List<RoleEntity> targetRoles = roleRepository.findByIdIn(request.roleIds());
        if (targetRoles.size() != request.roleIds().size()) {
            throw new ResourceNotFoundException(ErrorCode.ROLE_NOT_FOUND, "One or more roles were not found");
        }

        // Prevent revoking a role at or above actor's privilege level
        List<JpaUserRoleRepository.UserRoleSummaryRow> existingRoles =
                userRoleRepository.findAssignedRolesByUserId(userId);
        for (JpaUserRoleRepository.UserRoleSummaryRow existing : existingRoles) {
            PrivilegeEscalationPolicy.assertCanAssignRole(
                    actor.roles(),
                    actor.maxHierarchyLevel(),
                    existing.getHierarchyLevel(),
                    actor.permissions(),
                    Set.of()
            );
        }

        Map<UUID, Set<String>> permsByRole = loadRolePermissionsMap(request.roleIds());
        for (RoleEntity role : targetRoles) {
            PrivilegeEscalationPolicy.assertCanAssignRole(
                    actor.roles(),
                    actor.maxHierarchyLevel(),
                    role.getHierarchyLevel(),
                    actor.permissions(),
                    permsByRole.getOrDefault(role.getId(), Set.of())
            );
        }

        userRoleRepository.deleteAllByUserId(userId);
        Instant now = clock.instant();
        List<UserRoleEntity> newAssignments = new ArrayList<>(targetRoles.size());
        for (RoleEntity role : targetRoles) {
            UserRoleEntity entity = new UserRoleEntity();
            entity.setId(new UserRoleEntity.UserRoleId(userId, role.getId()));
            entity.setAssignedBy(actor.userId());
            entity.setAssignedAt(now);
            newAssignments.add(entity);
        }
        userRoleRepository.saveAll(newAssignments);
        invalidateUserPermissions(userId);

        return buildUserRolesResponse(userId);
    }

    @Transactional
    public UserRolesResponse assignRole(UUID userId, UUID roleId, AuthenticatedUser actor) {
        lockUserOrThrow(userId);
        RoleEntity role = roleRepository.findById(roleId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.ROLE_NOT_FOUND, "Role not found"));

        List<String> rolePermissions = rolePermissionRepository.findPermissionCodesByRoleId(roleId);
        PrivilegeEscalationPolicy.assertCanAssignRole(
                actor.roles(),
                actor.maxHierarchyLevel(),
                role.getHierarchyLevel(),
                actor.permissions(),
                rolePermissions
        );

        UserRoleEntity.UserRoleId id = new UserRoleEntity.UserRoleId(userId, roleId);
        if (!userRoleRepository.existsById(id)) {
            UserRoleEntity entity = new UserRoleEntity();
            entity.setId(id);
            entity.setAssignedBy(actor.userId());
            entity.setAssignedAt(clock.instant());
            userRoleRepository.save(entity);
            invalidateUserPermissions(userId);
        }
        return buildUserRolesResponse(userId);
    }

    @Transactional
    public void revokeRole(UUID userId, UUID roleId, AuthenticatedUser actor) {
        lockUserOrThrow(userId);
        RoleEntity role = roleRepository.findById(roleId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.ROLE_NOT_FOUND, "Role not found"));

        PrivilegeEscalationPolicy.assertCanAssignRole(
                actor.roles(),
                actor.maxHierarchyLevel(),
                role.getHierarchyLevel(),
                actor.permissions(),
                Set.of()
        );

        int removed = userRoleRepository.deleteByUserIdAndRoleId(userId, roleId);
        if (removed > 0) {
            invalidateUserPermissions(userId);
        }
    }

    private void invalidateUserPermissions(UUID userId) {
        permissionEvaluationService.evictUserCache(userId);
        outboxService.enqueue(
                "UserRole",
                userId,
                MessagingConstants.EVENT_PERMISSIONS_INVALIDATED,
                MessagingConstants.ROUTING_PERMISSIONS_INVALIDATED,
                Map.of("userId", userId)
        );
    }

    private UserRolesResponse buildUserRolesResponse(UUID userId) {
        List<JpaUserRoleRepository.UserRoleSummaryRow> rows = userRoleRepository.findAssignedRolesByUserId(userId);
        List<UserRolesResponse.AssignedRoleSummary> summaries = new ArrayList<>(rows.size());
        for (JpaUserRoleRepository.UserRoleSummaryRow row : rows) {
            summaries.add(new UserRolesResponse.AssignedRoleSummary(
                    row.getRoleId(),
                    row.getRoleName(),
                    row.getHierarchyLevel()
            ));
        }
        UserSecurityContextResolver.ResolvedSecuritySnapshot snapshot =
                permissionEvaluationService.resolveActiveUserSnapshot(userId);
        return new UserRolesResponse(userId, summaries, snapshot.permissions());
    }

    private Map<UUID, Set<String>> loadRolePermissionsMap(Set<UUID> roleIds) {
        Map<UUID, Set<String>> map = new HashMap<>(roleIds.size());
        for (JpaRolePermissionRepository.RolePermissionCodeRow row : rolePermissionRepository.findPermissionCodesByRoleIds(roleIds)) {
            map.computeIfAbsent(row.getRoleId(), k -> new LinkedHashSet<>()).add(row.getCode());
        }
        return map;
    }

    private void ensureUserExists(UUID userId) {
        if (!userRepository.existsById(userId)) {
            throw new ResourceNotFoundException(ErrorCode.USER_NOT_FOUND, "User account not found");
        }
    }

    private void lockUserOrThrow(UUID userId) {
        userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.USER_NOT_FOUND, "User account not found"));
    }
}
