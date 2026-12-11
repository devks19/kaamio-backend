package com.auth.main.features.rbac.api.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Schema(name = "CreatePermissionRequest", description = "Request payload to register a new RBAC permission")
public record CreatePermissionRequest(
        @Schema(description = "Unique permission code identifier", example = "booking:report:read", minLength = 3, maxLength = 100, requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "Permission code is required")
        @Size(min = 3, max = 100, message = "Permission code must be between 3 and 100 characters")
        String code,

        @Schema(description = "Protected domain resource", example = "booking-report", maxLength = 64, requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "Resource is required")
        @Size(max = 64, message = "Resource must not exceed 64 characters")
        String resource,

        @Schema(description = "Action permitted on the resource", example = "read", maxLength = 64, requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "Action is required")
        @Size(max = 64, message = "Action must not exceed 64 characters")
        String action,

        @Schema(description = "Optional permission description", example = "Allows reading booking reconciliation summaries", maxLength = 255, nullable = true)
        @Size(max = 255, message = "Description must not exceed 255 characters")
        String description
) {
}
