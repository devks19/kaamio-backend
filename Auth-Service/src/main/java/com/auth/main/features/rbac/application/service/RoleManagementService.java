package com.auth.main.features.rbac.application.service;

import com.auth.main.features.rbac.api.dto.request.CreateRoleRequest;
import com.auth.main.features.rbac.api.dto.request.UpdateRolePermissionsRequest;
import com.auth.main.features.rbac.api.dto.request.UpdateRoleRequest;
import com.auth.main.features.rbac.api.dto.response.RoleResponse;
import com.auth.main.features.rbac.domain.policy.PrivilegeEscalationPolicy;
import com.auth.main.features.rbac.infrastructure.persistence.entity.PermissionEntity;
import com.auth.main.features.rbac.infrastructure.persistence.entity.RoleEntity;
import com.auth.main.features.rbac.infrastructure.persistence.entity.RolePermissionEntity;
import com.auth.main.features.rbac.infrastructure.persistence.repository.JpaPermissionRepository;
import com.auth.main.features.rbac.infrastructure.persistence.repository.JpaRolePermissionRepository;
import com.auth.main.features.rbac.infrastructure.persistence.repository.JpaRoleRepository;
import com.auth.main.features.rbac.infrastructure.persistence.repository.JpaUserRoleRepository;
import com.auth.main.infrastructure.messaging.OutboxService;
import com.auth.main.infrastructure.security.AuthenticatedUser;
import com.auth.main.shared.constants.MessagingConstants;
import com.auth.main.shared.exception.ConflictException;
import com.auth.main.shared.exception.ErrorCode;
import com.auth.main.shared.exception.ForbiddenOperationException;
import com.auth.main.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class RoleManagementService {

    private final JpaRoleRepository roleRepository;
    private final JpaPermissionRepository permissionRepository;
    private final JpaRolePermissionRepository rolePermissionRepository;
    private final JpaUserRoleRepository userRoleRepository;
    private final PermissionEvaluationService permissionEvaluationService;
    private final OutboxService outboxService;
    private final Clock clock;

    @Transactional
    public RoleResponse createRole(CreateRoleRequest request, AuthenticatedUser actor) {
        String normalizedName = normalizeRoleName(request.name());
        PrivilegeEscalationPolicy.assertCanManageRole(
                actor.roles(),
                actor.maxHierarchyLevel(),
                false,
                request.hierarchyLevel()
        );

        if (roleRepository.existsByNameIgnoreCase(normalizedName)) {
            throw new ConflictException(ErrorCode.ROLE_ALREADY_EXISTS, "Role already exists: " + normalizedName);
        }

        Instant now = clock.instant();
        RoleEntity role = new RoleEntity();
        role.setId(UUID.randomUUID());
        role.setName(normalizedName);
        role.setDescription(request.description());
        role.setSystemRole(false);
        role.setHierarchyLevel(request.hierarchyLevel());
        role.setCreatedAt(now);
        role.setUpdatedAt(now);
        roleRepository.save(role);

        Set<String> assignedCodes = Set.of();
        if (request.permissionCodes() != null && !request.permissionCodes().isEmpty()) {
            List<PermissionEntity> permissions = resolveAndAuthorizePermissions(request.permissionCodes(), actor);
            saveRolePermissions(role.getId(), permissions, now);
            assignedCodes = extractCodes(permissions);
        }

        return toResponse(role, assignedCodes);
    }

    @Transactional(readOnly = true)
    public Page<RoleResponse> listRoles(Pageable pageable) {
        Page<RoleEntity> page = roleRepository.findAll(pageable);
        if (page.isEmpty()) {
            return page.map(r -> toResponse(r, Set.of()));
        }

        List<UUID> roleIds = new ArrayList<>(page.getNumberOfElements());
        for (RoleEntity role : page.getContent()) {
            roleIds.add(role.getId());
        }

        Map<UUID, Set<String>> permissionsByRole = new HashMap<>(roleIds.size());
        for (JpaRolePermissionRepository.RolePermissionCodeRow row : rolePermissionRepository.findPermissionCodesByRoleIds(roleIds)) {
            permissionsByRole.computeIfAbsent(row.getRoleId(), k -> new LinkedHashSet<>()).add(row.getCode());
        }

        return page.map(role -> toResponse(role, permissionsByRole.getOrDefault(role.getId(), Set.of())));
    }

    @Transactional(readOnly = true)
    public RoleResponse getRole(UUID roleId) {
        RoleEntity role = findRoleOrThrow(roleId);
        Set<String> permissions = new LinkedHashSet<>(rolePermissionRepository.findPermissionCodesByRoleId(roleId));
        return toResponse(role, permissions);
    }

    @Transactional
    public RoleResponse updateRole(UUID roleId, UpdateRoleRequest request, AuthenticatedUser actor) {
        RoleEntity role = findRoleForUpdateOrThrow(roleId);
        PrivilegeEscalationPolicy.assertCanManageRole(
                actor.roles(),
                actor.maxHierarchyLevel(),
                role.isSystemRole(),
                role.getHierarchyLevel()
        );

        if (request.hierarchyLevel() != null) {
            PrivilegeEscalationPolicy.assertCanManageRole(
                    actor.roles(),
                    actor.maxHierarchyLevel(),
                    role.isSystemRole(),
                    request.hierarchyLevel()
            );
            role.setHierarchyLevel(request.hierarchyLevel());
        }

        if (request.name() != null && !request.name().isBlank()) {
            String normalizedName = normalizeRoleName(request.name());
            if (!normalizedName.equalsIgnoreCase(role.getName())
                    && roleRepository.existsByNameIgnoreCase(normalizedName)) {
                throw new ConflictException(ErrorCode.ROLE_ALREADY_EXISTS, "Role already exists: " + normalizedName);
            }
            role.setName(normalizedName);
        }

        if (request.description() != null) {
            role.setDescription(request.description());
        }
        role.setUpdatedAt(clock.instant());
        roleRepository.save(role);

        invalidateRoleHolders(roleId);
        Set<String> permissions = new LinkedHashSet<>(rolePermissionRepository.findPermissionCodesByRoleId(roleId));
        return toResponse(role, permissions);
    }

    @Transactional
    public RoleResponse updateRolePermissions(
            UUID roleId,
            UpdateRolePermissionsRequest request,
            AuthenticatedUser actor
    ) {
        RoleEntity role = findRoleForUpdateOrThrow(roleId);
        PrivilegeEscalationPolicy.assertCanManageRole(
                actor.roles(),
                actor.maxHierarchyLevel(),
                role.isSystemRole(),
                role.getHierarchyLevel()
        );

        List<PermissionEntity> permissions = resolveAndAuthorizePermissions(request.permissionCodes(), actor);
        rolePermissionRepository.deleteAllByRoleId(roleId);
        Instant now = clock.instant();
        saveRolePermissions(roleId, permissions, now);
        role.setUpdatedAt(now);
        roleRepository.save(role);

        invalidateRoleHolders(roleId);
        return toResponse(role, extractCodes(permissions));
    }

    @Transactional
    public void deleteRole(UUID roleId, AuthenticatedUser actor) {
        RoleEntity role = findRoleForUpdateOrThrow(roleId);
        if (role.isSystemRole()) {
            throw new ForbiddenOperationException(
                    ErrorCode.SYSTEM_RESOURCE_PROTECTED,
                    "System roles cannot be deleted"
            );
        }
        PrivilegeEscalationPolicy.assertCanManageRole(
                actor.roles(),
                actor.maxHierarchyLevel(),
                false,
                role.getHierarchyLevel()
        );
        if (userRoleRepository.existsByIdRoleId(roleId)) {
            throw new ConflictException(
                    ErrorCode.ROLE_IN_USE,
                    "Cannot delete role because it is currently assigned to one or more users"
            );
        }
        rolePermissionRepository.deleteAllByRoleId(roleId);
        roleRepository.delete(role);
    }

    private void invalidateRoleHolders(UUID roleId) {
        List<UUID> affectedUserIds = userRoleRepository.findUserIdsByRoleId(roleId);
        if (!affectedUserIds.isEmpty()) {
            permissionEvaluationService.evictUsersCache(affectedUserIds);
            outboxService.enqueue(
                    "Role",
                    roleId,
                    MessagingConstants.EVENT_PERMISSIONS_INVALIDATED,
                    MessagingConstants.ROUTING_PERMISSIONS_INVALIDATED,
                    Map.of("roleId", roleId, "affectedUserCount", affectedUserIds.size())
            );
        }
    }

    private List<PermissionEntity> resolveAndAuthorizePermissions(
            Collection<String> rawCodes,
            AuthenticatedUser actor
    ) {
        if (rawCodes == null || rawCodes.isEmpty()) {
            return List.of();
        }
        Set<String> normalizedCodes = new LinkedHashSet<>();
        for (String code : rawCodes) {
            if (code != null && !code.isBlank()) {
                normalizedCodes.add(code.trim().toLowerCase(Locale.ROOT));
            }
        }
        if (normalizedCodes.isEmpty()) {
            return List.of();
        }

        PrivilegeEscalationPolicy.assertCanGrantPermissions(actor.roles(), actor.permissions(), normalizedCodes);

        List<PermissionEntity> found = permissionRepository.findByCodeIn(normalizedCodes);
        if (found.size() != normalizedCodes.size()) {
            throw new ResourceNotFoundException(
                    ErrorCode.PERMISSION_NOT_FOUND,
                    "One or more specified permission codes do not exist"
            );
        }
        return found;
    }

    private void saveRolePermissions(UUID roleId, List<PermissionEntity> permissions, Instant now) {
        if (permissions.isEmpty()) {
            return;
        }
        List<RolePermissionEntity> entities = new ArrayList<>(permissions.size());
        for (PermissionEntity permission : permissions) {
            RolePermissionEntity rp = new RolePermissionEntity();
            rp.setId(new RolePermissionEntity.RolePermissionId(roleId, permission.getId()));
            rp.setAssignedAt(now);
            entities.add(rp);
        }
        rolePermissionRepository.saveAll(entities);
    }

    private Set<String> extractCodes(List<PermissionEntity> permissions) {
        Set<String> codes = new LinkedHashSet<>(permissions.size());
        for (PermissionEntity permission : permissions) {
            codes.add(permission.getCode());
        }
        return Set.copyOf(codes);
    }

    private RoleEntity findRoleOrThrow(UUID roleId) {
        return roleRepository.findById(roleId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.ROLE_NOT_FOUND, "Role not found"));
    }

    private RoleEntity findRoleForUpdateOrThrow(UUID roleId) {
        return roleRepository.findByIdForUpdate(roleId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.ROLE_NOT_FOUND, "Role not found"));
    }

    private String normalizeRoleName(String rawName) {
        String trimmed = rawName.trim().toUpperCase(Locale.ROOT);
        return trimmed.startsWith("ROLE_") ? trimmed : "ROLE_" + trimmed;
    }

    private RoleResponse toResponse(RoleEntity entity, Set<String> permissions) {
        return new RoleResponse(
                entity.getId(),
                entity.getName(),
                entity.getDescription(),
                entity.isSystemRole(),
                entity.getHierarchyLevel(),
                permissions,
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }
}
