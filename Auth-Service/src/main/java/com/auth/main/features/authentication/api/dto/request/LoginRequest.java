package com.auth.main.features.authentication.api.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

@Schema(name = "LoginRequest", description = "Credentials used to authenticate and obtain JWT and refresh tokens")
public record LoginRequest(
        @Schema(description = "Registered account email address", example = "aarav.sharma@kaamio.com", format = "email", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "Email is required")
        @Email(message = "Email must be valid")
        String email,

        @Schema(description = "Plaintext password over TLS", example = "StrongPass!2026", format = "password", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "Password is required")
        String password
) {
}
