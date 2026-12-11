package com.employee.main.features.employee.api.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;

import java.util.UUID;

@Schema(name = "AssignManagerRequest", description = "Reporting manager assignment or removal payload")
public record AssignManagerRequest(
        @Schema(description = "Manager employee UUID (set null to clear reporting manager)", format = "uuid", nullable = true)
        UUID managerId,

        @Schema(description = "Optional organizational change reason", maxLength = 255, nullable = true)
        @Size(max = 255, message = "Reason must not exceed 255 characters")
        String reason,

        @Schema(description = "Expected optimistic locking version", nullable = true)
        Long version
) {
}
