package com.auth.main.features.authentication.api.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Schema(name = "RegisterRequest", description = "Request payload to register a new user account")
public record RegisterRequest(
        @Schema(description = "Unique account email address", example = "aarav.sharma@kaamio.com", format = "email", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "Email is required")
        @Email(message = "Email must be valid")
        @Size(max = 255, message = "Email must not exceed 255 characters")
        String email,

        @Schema(description = "Account password meeting password policy rules", example = "StrongPass!2026", format = "password", minLength = 8, maxLength = 128, requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "Password is required")
        @Size(min = 8, max = 128, message = "Password must be between 8 and 128 characters")
        String password,

        @Schema(description = "Optional self-registration account type (defaults to CUSTOMER when omitted)", example = "CUSTOMER", nullable = true, requiredMode = Schema.RequiredMode.NOT_REQUIRED)
        String accountType
) {
}
