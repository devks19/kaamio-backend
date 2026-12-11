package com.auth.main.features.authentication.api.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(name = "AuthTokenResponse", description = "Issued access JWT, rotating refresh token, expiration TTL, and authenticated user summary")
public record AuthTokenResponse(
        @Schema(description = "Short-lived signed HS256 JWT access token", example = "<jwt-access-token>")
        String accessToken,

        @Schema(description = "Rotating opaque refresh token", example = "<opaque-refresh-token>")
        String refreshToken,

        @Schema(description = "OAuth2 token type", example = "Bearer")
        String tokenType,

        @Schema(description = "Access token lifetime in seconds", example = "900")
        long expiresInSeconds,

        @Schema(description = "Summary of the authenticated account and effective authorization scope")
        UserSummaryResponse user
) {
}
