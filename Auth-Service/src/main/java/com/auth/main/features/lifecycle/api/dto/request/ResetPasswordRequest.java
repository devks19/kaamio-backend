package com.auth.main.features.lifecycle.api.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Schema(name = "ResetPasswordRequest", description = "Single-use password reset token and new password")
public record ResetPasswordRequest(
        @Schema(description = "Single-use opaque password reset token", example = "<reset-token>", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "Reset token is required")
        String token,

        @Schema(description = "New password meeting strength requirements", example = "ResetPass!2026", format = "password", minLength = 8, maxLength = 128, requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "New password is required")
        @Size(min = 8, max = 128, message = "New password must be between 8 and 128 characters")
        String newPassword
) {
}
