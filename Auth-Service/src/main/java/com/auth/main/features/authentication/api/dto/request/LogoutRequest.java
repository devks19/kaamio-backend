package com.auth.main.features.authentication.api.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(name = "LogoutRequest", description = "Optional refresh token to revoke during logout in addition to the current access token JTI")
public record LogoutRequest(
        @Schema(description = "Optional opaque refresh token bound to the current session", example = "<opaque-refresh-token>", nullable = true, requiredMode = Schema.RequiredMode.NOT_REQUIRED)
        String refreshToken
) {
}
