package com.auth.main.features.authentication.api.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

@Schema(name = "RefreshTokenRequest", description = "Request payload to rotate an active refresh token")
public record RefreshTokenRequest(
        @Schema(description = "Opaque refresh token previously issued on login or refresh", example = "<opaque-refresh-token>", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "Refresh token is required")
        String refreshToken
) {
}
