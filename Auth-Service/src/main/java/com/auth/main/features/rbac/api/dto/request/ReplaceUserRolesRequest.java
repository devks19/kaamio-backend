package com.auth.main.features.rbac.api.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;

import java.util.Set;
import java.util.UUID;

@Schema(name = "ReplaceUserRolesRequest", description = "Complete replacement set of role UUIDs assigned to a user")
public record ReplaceUserRolesRequest(
        @Schema(description = "Non-empty set of target role UUIDs", example = "[\"11111111-1111-1111-1111-111111111111\"]", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotEmpty(message = "At least one role ID must be specified")
        Set<UUID> roleIds
) {
}
