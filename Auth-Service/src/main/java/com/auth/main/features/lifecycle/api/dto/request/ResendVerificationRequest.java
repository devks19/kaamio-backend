package com.auth.main.features.lifecycle.api.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Schema(name = "ResendVerificationRequest", description = "Request payload to resend an email verification link")
public record ResendVerificationRequest(
        @Schema(description = "Unverified account email address", example = "aarav.sharma@kaamio.com", format = "email", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "Email is required")
        @Email(message = "Email must be valid")
        @Size(max = 255, message = "Email must not exceed 255 characters")
        String email
) {
}
