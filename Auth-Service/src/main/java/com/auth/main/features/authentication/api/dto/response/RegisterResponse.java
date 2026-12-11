package com.auth.main.features.authentication.api.dto.response;

import com.auth.main.features.authentication.domain.enums.AccountStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.Set;
import java.util.UUID;

@Schema(name = "RegisterResponse", description = "Registered user summary returned upon account creation")
public record RegisterResponse(
        @Schema(description = "Generated auth user UUID", example = "550e8400-e29b-41d4-a716-446655440000", format = "uuid")
        UUID userId,

        @Schema(description = "Registered normalized email address", example = "aarav.sharma@kaamio.com", format = "email")
        String email,

        @Schema(description = "Initial account lifecycle state", example = "PENDING_VERIFICATION")
        AccountStatus status,

        @Schema(description = "Whether the account email has been verified", example = "false")
        boolean emailVerified,

        @Schema(description = "Initial RBAC role names assigned to the account", example = "[\"CUSTOMER\"]")
        Set<String> roles
) {
}
