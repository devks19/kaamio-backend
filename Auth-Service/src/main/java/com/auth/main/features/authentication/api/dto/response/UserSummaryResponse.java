package com.auth.main.features.authentication.api.dto.response;

import com.auth.main.features.authentication.domain.enums.AccountStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.Set;
import java.util.UUID;

@Schema(name = "UserSummaryResponse", description = "Authenticated user account and authorization summary")
public record UserSummaryResponse(
        @Schema(description = "Auth user UUID", example = "550e8400-e29b-41d4-a716-446655440000", format = "uuid")
        UUID userId,

        @Schema(description = "Account email address", example = "aarav.sharma@kaamio.com", format = "email")
        String email,

        @Schema(description = "Current account lifecycle status", example = "ACTIVE")
        AccountStatus status,

        @Schema(description = "Email verification indicator", example = "true")
        boolean emailVerified,

        @Schema(description = "Assigned RBAC role names", example = "[\"CUSTOMER\"]")
        Set<String> roles,

        @Schema(description = "Flattened effective RBAC permission codes", example = "[\"auth:self:manage\", \"customer:self:write\"]")
        Set<String> permissions
) {
}
