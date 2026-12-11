package com.auth.main.features.rbac.api.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;

@Schema(name = "UpdatePermissionRequest", description = "Request payload to update permission metadata")
public record UpdatePermissionRequest(
        @Schema(description = "Updated human-readable permission description", example = "Allows viewing customer invoices", maxLength = 255, nullable = true)
        @Size(max = 255, message = "Description must not exceed 255 characters")
        String description
) {
}
