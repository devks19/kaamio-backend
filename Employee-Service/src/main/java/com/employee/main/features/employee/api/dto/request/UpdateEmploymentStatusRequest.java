package com.employee.main.features.employee.api.dto.request;

import com.employee.main.features.employee.domain.enums.EmploymentStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

@Schema(name = "UpdateEmploymentStatusRequest", description = "Employment status transition request")
public record UpdateEmploymentStatusRequest(
        @Schema(description = "Target employment status", example = "ON_LEAVE", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "Target employment status is required")
        EmploymentStatus status,

        @Schema(description = "Effective date for status transition (e.g. termination date)", example = "2026-12-15", format = "date", nullable = true)
        LocalDate effectiveDate,

        @Schema(description = "Audit reason for transition", maxLength = 255, nullable = true)
        @Size(max = 255, message = "Reason must not exceed 255 characters")
        String reason,

        @Schema(description = "Expected optimistic locking version", nullable = true)
        Long version
) {
}
