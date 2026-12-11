package com.auth.main.features.lifecycle.api.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;

@Schema(name = "AccountStatusChangeRequest", description = "Optional administrative or self-service reason for changing account status")
public record AccountStatusChangeRequest(
        @Schema(description = "Human-readable reason recorded on the account audit history", example = "Verified identity completed", maxLength = 255, nullable = true)
        @Size(max = 255, message = "Reason must not exceed 255 characters")
        String reason
) {
}
