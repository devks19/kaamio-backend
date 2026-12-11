package com.employee.main.features.organization.api.dto.response;

import com.employee.main.features.organization.infrastructure.persistence.entity.DepartmentEntity;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Schema(name = "DepartmentResponse", description = "Organizational department definition")
public record DepartmentResponse(
        @Schema(description = "Department UUID", format = "uuid")
        UUID departmentId,
        @Schema(description = "Unique department code", example = "FIELD_OPS")
        String code,
        @Schema(description = "Department name", example = "Field Operations")
        String name,
        @Schema(description = "Department description", nullable = true)
        String description,
        @Schema(description = "Active indicator", example = "true")
        boolean active,
        @Schema(description = "Optimistic locking version", example = "1")
        long version,
        @Schema(description = "UTC creation timestamp")
        Instant createdAt,
        @Schema(description = "UTC last update timestamp")
        Instant updatedAt
) {
    public static DepartmentResponse from(DepartmentEntity entity) {
        return new DepartmentResponse(
                entity.getId(),
                entity.getCode(),
                entity.getName(),
                entity.getDescription(),
                entity.isActive(),
                entity.getVersion(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }

    public record CatalogCache(List<DepartmentResponse> items) {
    }
}
