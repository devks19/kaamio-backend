package com.auth.main.features.rbac.api.controller;

import com.auth.main.features.rbac.api.dto.request.CreateRoleRequest;
import com.auth.main.features.rbac.api.dto.request.UpdateRolePermissionsRequest;
import com.auth.main.features.rbac.api.dto.request.UpdateRoleRequest;
import com.auth.main.features.rbac.api.dto.response.RoleResponse;
import com.auth.main.features.rbac.application.service.RoleManagementService;
import com.auth.main.infrastructure.security.AuthenticatedUser;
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
import org.springframework.security.core.annotation.AuthenticationPrincipal;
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
@RequestMapping("/api/v1/rbac/roles")
@RequiredArgsConstructor
@Tag(name = "RBAC Roles", description = "Creation, listing, updating, permission binding, and deletion of RBAC roles.")
@SecurityRequirement(name = "bearerAuth")
public class RoleController {

    private final RoleManagementService roleManagementService;
    private final ResponseFactory responseFactory;

    @PostMapping
    @PreAuthorize("@authz.hasPermission(authentication, 'auth:role:write')")
    @Operation(summary = "Create role", description = "Creates an RBAC role with hierarchy level and optional initial permission bindings.")
    public ResponseEntity<ApiResponse<RoleResponse>> createRole(
            @Valid @RequestBody CreateRoleRequest request,
            @AuthenticationPrincipal AuthenticatedUser actor,
            HttpServletRequest httpRequest
    ) {
        RoleResponse created = roleManagementService.createRole(request, actor);
        return responseFactory.created("Role created successfully", created, httpRequest);
    }

    @GetMapping
    @PreAuthorize("@authz.hasPermission(authentication, 'auth:role:read')")
    @Operation(summary = "List roles (paginated)", description = "Retrieves roles ordered by hierarchy level descending.")
    public ResponseEntity<ApiResponse<List<RoleResponse>>> listRoles(
            @ParameterObject @PageableDefault(size = 20, sort = "hierarchyLevel", direction = Sort.Direction.DESC) Pageable pageable,
            HttpServletRequest httpRequest
    ) {
        Page<RoleResponse> roles = roleManagementService.listRoles(pageable);
        return responseFactory.paged("Roles retrieved successfully", roles, httpRequest);
    }

    @GetMapping("/{roleId}")
    @PreAuthorize("@authz.hasPermission(authentication, 'auth:role:read')")
    @Operation(summary = "Get role by ID", description = "Retrieves a role definition and its granted permissions.")
    public ResponseEntity<ApiResponse<RoleResponse>> getRole(
            @Parameter(description = "Role UUID") @PathVariable UUID roleId,
            HttpServletRequest httpRequest
    ) {
        RoleResponse role = roleManagementService.getRole(roleId);
        return responseFactory.ok("Role retrieved successfully", role, httpRequest);
    }

    @PutMapping("/{roleId}")
    @PreAuthorize("@authz.hasPermission(authentication, 'auth:role:write')")
    @Operation(summary = "Update role metadata", description = "Updates role name, description, or hierarchy level and invalidates cached authorization state.")
    public ResponseEntity<ApiResponse<RoleResponse>> updateRole(
            @Parameter(description = "Role UUID") @PathVariable UUID roleId,
            @Valid @RequestBody UpdateRoleRequest request,
            @AuthenticationPrincipal AuthenticatedUser actor,
            HttpServletRequest httpRequest
    ) {
        RoleResponse updated = roleManagementService.updateRole(roleId, request, actor);
        return responseFactory.ok("Role updated successfully", updated, httpRequest);
    }

    @PutMapping("/{roleId}/permissions")
    @PreAuthorize("@authz.hasPermission(authentication, 'auth:role:write')")
    @Operation(summary = "Replace permissions assigned to role", description = "Replaces the permission set bound to a role and invalidates cached permissions.")
    public ResponseEntity<ApiResponse<RoleResponse>> updateRolePermissions(
            @Parameter(description = "Role UUID") @PathVariable UUID roleId,
            @Valid @RequestBody UpdateRolePermissionsRequest request,
            @AuthenticationPrincipal AuthenticatedUser actor,
            HttpServletRequest httpRequest
    ) {
        RoleResponse updated = roleManagementService.updateRolePermissions(roleId, request, actor);
        return responseFactory.ok("Role permissions updated successfully", updated, httpRequest);
    }

    @DeleteMapping("/{roleId}")
    @PreAuthorize("@authz.hasPermission(authentication, 'auth:role:write')")
    @Operation(summary = "Delete role", description = "Deletes a non-system role and clears associated mappings.")
    public ResponseEntity<Void> deleteRole(
            @Parameter(description = "Role UUID") @PathVariable UUID roleId,
            @AuthenticationPrincipal AuthenticatedUser actor
    ) {
        roleManagementService.deleteRole(roleId, actor);
        return responseFactory.noContent();
    }
}
