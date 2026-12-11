package com.auth.main.features.rbac.api.controller;

import com.auth.main.features.rbac.api.dto.request.CreatePermissionRequest;
import com.auth.main.features.rbac.api.dto.request.UpdatePermissionRequest;
import com.auth.main.features.rbac.api.dto.response.PermissionResponse;
import com.auth.main.features.rbac.application.service.PermissionManagementService;
import com.auth.main.shared.response.ApiResponse;
import com.auth.main.shared.response.ResponseFactory;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/rbac/permissions")
@RequiredArgsConstructor
@Tag(name = "RBAC Permissions", description = "Creation, listing, updating, and deletion of fine-grained RBAC permissions.")
@SecurityRequirement(name = "bearerAuth")
public class PermissionController {

    private final PermissionManagementService permissionManagementService;
    private final ResponseFactory responseFactory;

    @PostMapping
    @PreAuthorize("@authz.hasPermission(authentication, 'auth:permission:write')")
    @Operation(summary = "Create permission", description = "Registers a new custom RBAC permission code.")
    public ResponseEntity<ApiResponse<PermissionResponse>> createPermission(
            @Valid @RequestBody CreatePermissionRequest request,
            HttpServletRequest httpRequest
    ) {
        PermissionResponse created = permissionManagementService.createPermission(request);
        return responseFactory.created("Permission created successfully", created, httpRequest);
    }

    @GetMapping
    @PreAuthorize("@authz.hasPermission(authentication, 'auth:permission:read')")
    @Operation(summary = "List permissions (paginated)", description = "Retrieves a paginated list of RBAC permissions sorted by permission code.")
    public ResponseEntity<ApiResponse<List<PermissionResponse>>> listPermissions(
            @ParameterObject @PageableDefault(size = 20, sort = "code", direction = Sort.Direction.ASC) Pageable pageable,
            HttpServletRequest httpRequest
    ) {
        Page<PermissionResponse> permissions = permissionManagementService.listPermissions(pageable);
        return responseFactory.paged("Permissions retrieved successfully", permissions, httpRequest);
    }

    @GetMapping("/{permissionId}")
    @PreAuthorize("@authz.hasPermission(authentication, 'auth:permission:read')")
    @Operation(summary = "Get permission by ID", description = "Fetches details of a single permission by UUID.")
    public ResponseEntity<ApiResponse<PermissionResponse>> getPermission(
            @Parameter(description = "Permission UUID") @PathVariable UUID permissionId,
            HttpServletRequest httpRequest
    ) {
        PermissionResponse permission = permissionManagementService.getPermission(permissionId);
        return responseFactory.ok("Permission retrieved successfully", permission, httpRequest);
    }

    @PutMapping("/{permissionId}")
    @PreAuthorize("@authz.hasPermission(authentication, 'auth:permission:write')")
    @Operation(summary = "Update permission", description = "Updates mutable permission metadata such as description.")
    public ResponseEntity<ApiResponse<PermissionResponse>> updatePermission(
            @Parameter(description = "Permission UUID") @PathVariable UUID permissionId,
            @Valid @RequestBody UpdatePermissionRequest request,
            HttpServletRequest httpRequest
    ) {
        PermissionResponse updated = permissionManagementService.updatePermission(permissionId, request);
        return responseFactory.ok("Permission updated successfully", updated, httpRequest);
    }

    @DeleteMapping("/{permissionId}")
    @PreAuthorize("@authz.hasPermission(authentication, 'auth:permission:write')")
    @Operation(summary = "Delete permission", description = "Deletes a non-system permission that is no longer protected.")
    public ResponseEntity<Void> deletePermission(@Parameter(description = "Permission UUID") @PathVariable UUID permissionId) {
        permissionManagementService.deletePermission(permissionId);
        return responseFactory.noContent();
    }
}
