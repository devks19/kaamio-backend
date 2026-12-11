package com.employee.main.features.organization.api.dto.response;

import com.employee.main.features.organization.infrastructure.persistence.entity.DesignationEntity;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Schema(name = "DesignationResponse", description = "Job designation and grade-level definition")
public record DesignationResponse(
        @Schema(description = "Designation UUID", format = "uuid")
        UUID designationId,
        @Schema(description = "Unique designation code", example = "TECH_SENIOR")
        String code,
        @Schema(description = "Designation title", example = "Senior Field Technician")
        String title,
        @Schema(description = "Grade level", example = "5")
        int gradeLevel,
        @Schema(description = "Description", nullable = true)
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
    public static DesignationResponse from(DesignationEntity entity) {
        return new DesignationResponse(
                entity.getId(),
                entity.getCode(),
                entity.getTitle(),
                entity.getGradeLevel(),
                entity.getDescription(),
                entity.isActive(),
                entity.getVersion(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }

    public record CatalogCache(List<DesignationResponse> items) {
    }
}
