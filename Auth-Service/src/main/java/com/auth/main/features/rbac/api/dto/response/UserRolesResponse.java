package com.auth.main.features.rbac.api.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;
import java.util.Set;
import java.util.UUID;

@Schema(name = "UserRolesResponse", description = "Assigned roles and flattened effective permissions for a user")
public record UserRolesResponse(
        @Schema(description = "Auth user UUID", example = "550e8400-e29b-41d4-a716-446655440000", format = "uuid")
        UUID userId,

        @Schema(description = "Roles currently bound to the user")
        List<AssignedRoleSummary> roles,

        @Schema(description = "Flattened union of effective permission codes", example = "[\"auth:self:manage\", \"customer:self:read\"]")
        Set<String> effectivePermissions
) {
    @Schema(name = "AssignedRoleSummary", description = "Compact summary of an assigned RBAC role")
    public record AssignedRoleSummary(
            @Schema(description = "Role UUID", example = "11111111-1111-1111-1111-111111111111", format = "uuid")
            UUID roleId,

            @Schema(description = "Role name", example = "CUSTOMER")
            String roleName,

            @Schema(description = "Hierarchy level", example = "10")
            int hierarchyLevel
    ) {
    }
}
