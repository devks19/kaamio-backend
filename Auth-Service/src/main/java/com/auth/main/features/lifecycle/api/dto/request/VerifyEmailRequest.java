package com.auth.main.features.lifecycle.api.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

@Schema(name = "VerifyEmailRequest", description = "Single-use email verification token")
public record VerifyEmailRequest(
        @Schema(description = "Opaque single-use email verification token", example = "<verification-token>", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "Verification token is required")
        String token
) {
}
