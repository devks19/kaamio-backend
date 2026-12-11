package com.employee.main.features.employee.api.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

@Schema(name = "AssignDepartmentRequest", description = "Department reassignment payload")
public record AssignDepartmentRequest(
        @Schema(description = "Target active department UUID", format = "uuid", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "departmentId is required")
        UUID departmentId,

        @Schema(description = "Optional organizational transfer reason", maxLength = 255, nullable = true)
        @Size(max = 255, message = "Reason must not exceed 255 characters")
        String reason,

        @Schema(description = "Expected optimistic locking version", nullable = true)
        Long version
) {
}
