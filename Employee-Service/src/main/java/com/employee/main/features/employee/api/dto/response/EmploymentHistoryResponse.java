package com.employee.main.features.employee.api.dto.response;

import com.employee.main.features.employee.domain.enums.EmployeeHistoryAction;
import com.employee.main.features.employee.infrastructure.persistence.entity.EmploymentHistoryEntity;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.UUID;

@Schema(name = "EmploymentHistoryResponse", description = "Immutable audit record of organizational or employment lifecycle changes")
public record EmploymentHistoryResponse(
        @Schema(description = "History record UUID", format = "uuid")
        UUID historyId,
        @Schema(description = "Employee UUID", format = "uuid")
        UUID employeeId,
        @Schema(description = "Type of employment mutation", example = "DEPARTMENT_ASSIGNED")
        EmployeeHistoryAction action,
        @Schema(description = "Previous field value", nullable = true)
        String previousValue,
        @Schema(description = "Updated field value", nullable = true)
        String newValue,
        @Schema(description = "Optional reason supplied for change", nullable = true)
        String reason,
        @Schema(description = "Actor user UUID who performed the mutation", format = "uuid", nullable = true)
        UUID changedBy,
        @Schema(description = "UTC mutation timestamp")
        Instant changedAt
) {
    public static EmploymentHistoryResponse from(EmploymentHistoryEntity entity) {
        return new EmploymentHistoryResponse(
                entity.getId(),
                entity.getEmployeeId(),
                entity.getAction(),
                entity.getPreviousValue(),
                entity.getNewValue(),
                entity.getReason(),
                entity.getChangedBy(),
                entity.getChangedAt()
        );
    }
}
