package com.auth.main.features.rbac.api.controller;

import com.auth.main.features.rbac.api.dto.request.EvaluatePermissionsRequest;
import com.auth.main.features.rbac.api.dto.request.ReplaceUserRolesRequest;
import com.auth.main.features.rbac.api.dto.response.PermissionEvaluationResponse;
import com.auth.main.features.rbac.api.dto.response.UserRolesResponse;
import com.auth.main.features.rbac.application.service.PermissionEvaluationService;
import com.auth.main.features.rbac.application.service.UserRoleService;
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

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/rbac")
@RequiredArgsConstructor
@Tag(name = "User Roles & Evaluation", description = "Assigning/revoking user roles and evaluating effective permissions.")
@SecurityRequirement(name = "bearerAuth")
public class UserRoleController {

    private final UserRoleService userRoleService;
    private final PermissionEvaluationService permissionEvaluationService;
    private final ResponseFactory responseFactory;

    @GetMapping("/users/{userId}/roles")
    @PreAuthorize("@authz.canAccessUser(authentication, #userId, 'auth:role:read')")
    @Operation(summary = "Get roles and effective permissions for user", description = "Retrieves all assigned roles and flattened effective permissions for a user.")
    public ResponseEntity<ApiResponse<UserRolesResponse>> getUserRoles(
            @Parameter(description = "Target user UUID") @PathVariable UUID userId,
            HttpServletRequest httpRequest
    ) {
        UserRolesResponse response = userRoleService.getUserRoles(userId);
        return responseFactory.ok("User roles retrieved successfully", response, httpRequest);
    }

    @PutMapping("/users/{userId}/roles")
    @PreAuthorize("@authz.hasPermission(authentication, 'auth:user-role:assign')")
    @Operation(summary = "Replace user roles", description = "Replaces the full set of roles bound to a user with privilege-escalation protection.")
    public ResponseEntity<ApiResponse<UserRolesResponse>> replaceUserRoles(
            @Parameter(description = "Target user UUID") @PathVariable UUID userId,
            @Valid @RequestBody ReplaceUserRolesRequest request,
            @AuthenticationPrincipal AuthenticatedUser actor,
            HttpServletRequest httpRequest
    ) {
        UserRolesResponse response = userRoleService.replaceUserRoles(userId, request, actor);
        return responseFactory.ok("User roles updated successfully", response, httpRequest);
    }

    @PostMapping("/users/{userId}/roles/{roleId}")
    @PreAuthorize("@authz.hasPermission(authentication, 'auth:user-role:assign')")
    @Operation(summary = "Assign role to user", description = "Grants an additional role to the target user.")
    public ResponseEntity<ApiResponse<UserRolesResponse>> assignRole(
            @Parameter(description = "Target user UUID") @PathVariable UUID userId,
            @Parameter(description = "Role UUID") @PathVariable UUID roleId,
            @AuthenticationPrincipal AuthenticatedUser actor,
            HttpServletRequest httpRequest
    ) {
        UserRolesResponse response = userRoleService.assignRole(userId, roleId, actor);
        return responseFactory.ok("Role assigned to user successfully", response, httpRequest);
    }

    @DeleteMapping("/users/{userId}/roles/{roleId}")
    @PreAuthorize("@authz.hasPermission(authentication, 'auth:user-role:assign')")
    @Operation(summary = "Revoke role from user", description = "Removes a specific role assignment from the target user.")
    public ResponseEntity<Void> revokeRole(
            @Parameter(description = "Target user UUID") @PathVariable UUID userId,
            @Parameter(description = "Role UUID") @PathVariable UUID roleId,
            @AuthenticationPrincipal AuthenticatedUser actor
    ) {
        userRoleService.revokeRole(userId, roleId, actor);
        return responseFactory.noContent();
    }

    @PostMapping("/permissions/evaluate")
    @PreAuthorize("@authz.canEvaluatePermissions(authentication, #request.userId())")
    @Operation(summary = "Evaluate authorization decision for user", description = "Evaluates whether the target user satisfies the required permission codes or role names.")
    public ResponseEntity<ApiResponse<PermissionEvaluationResponse>> evaluatePermissions(
            @Valid @RequestBody EvaluatePermissionsRequest request,
            HttpServletRequest httpRequest
    ) {
        PermissionEvaluationResponse response = permissionEvaluationService.evaluate(request);
        return responseFactory.ok("Permissions evaluated successfully", response, httpRequest);
    }
}
