package com.auth.main.features.rbac.application.service;

import com.auth.main.features.rbac.api.dto.request.CreatePermissionRequest;
import com.auth.main.features.rbac.api.dto.request.UpdatePermissionRequest;
import com.auth.main.features.rbac.api.dto.response.PermissionResponse;
import com.auth.main.features.rbac.infrastructure.persistence.entity.PermissionEntity;
import com.auth.main.features.rbac.infrastructure.persistence.repository.JpaPermissionRepository;
import com.auth.main.features.rbac.infrastructure.persistence.repository.JpaRolePermissionRepository;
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
import java.util.Locale;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class PermissionManagementService {

    private final JpaPermissionRepository permissionRepository;
    private final JpaRolePermissionRepository rolePermissionRepository;
    private final Clock clock;

    @Transactional
    public PermissionResponse createPermission(CreatePermissionRequest request) {
        String code = request.code().trim().toLowerCase(Locale.ROOT);
        String resource = request.resource().trim().toLowerCase(Locale.ROOT);
        String action = request.action().trim().toLowerCase(Locale.ROOT);

        if (permissionRepository.existsByCodeIgnoreCase(code)
                || permissionRepository.existsByResourceIgnoreCaseAndActionIgnoreCase(resource, action)) {
            throw new ConflictException(
                    ErrorCode.PERMISSION_ALREADY_EXISTS,
                    "Permission with this code or resource/action already exists"
            );
        }

        Instant now = clock.instant();
        PermissionEntity entity = new PermissionEntity();
        entity.setId(UUID.randomUUID());
        entity.setCode(code);
        entity.setResource(resource);
        entity.setAction(action);
        entity.setDescription(request.description());
        entity.setSystemPermission(false);
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);

        return toResponse(permissionRepository.save(entity));
    }

    @Transactional(readOnly = true)
    public Page<PermissionResponse> listPermissions(Pageable pageable) {
        return permissionRepository.findAll(pageable).map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public PermissionResponse getPermission(UUID permissionId) {
        PermissionEntity entity = permissionRepository.findById(permissionId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        ErrorCode.PERMISSION_NOT_FOUND,
                        "Permission not found"
                ));
        return toResponse(entity);
    }

    @Transactional
    public PermissionResponse updatePermission(UUID permissionId, UpdatePermissionRequest request) {
        PermissionEntity entity = permissionRepository.findById(permissionId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        ErrorCode.PERMISSION_NOT_FOUND,
                        "Permission not found"
                ));

        if (entity.isSystemPermission()) {
            throw new ForbiddenOperationException(
                    ErrorCode.SYSTEM_RESOURCE_PROTECTED,
                    "System permissions cannot be modified"
            );
        }

        if (request.description() != null) {
            entity.setDescription(request.description());
        }
        entity.setUpdatedAt(clock.instant());
        return toResponse(permissionRepository.save(entity));
    }

    @Transactional
    public void deletePermission(UUID permissionId) {
        PermissionEntity entity = permissionRepository.findById(permissionId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        ErrorCode.PERMISSION_NOT_FOUND,
                        "Permission not found"
                ));

        if (entity.isSystemPermission()) {
            throw new ForbiddenOperationException(
                    ErrorCode.SYSTEM_RESOURCE_PROTECTED,
                    "System permissions cannot be deleted"
            );
        }
        if (rolePermissionRepository.existsByIdPermissionId(permissionId)) {
            throw new ConflictException(
                    ErrorCode.PERMISSION_IN_USE,
                    "Cannot delete permission because it is currently assigned to one or more roles"
            );
        }

        permissionRepository.delete(entity);
    }

    private PermissionResponse toResponse(PermissionEntity entity) {
        return new PermissionResponse(
                entity.getId(),
                entity.getCode(),
                entity.getResource(),
                entity.getAction(),
                entity.getDescription(),
                entity.isSystemPermission(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }
}
