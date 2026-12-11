package com.core.main.features.catalog.api.dto.response;

import com.core.main.features.catalog.infrastructure.persistence.entity.ServiceCategoryEntity;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ServiceCategoryResponse(
        UUID categoryId,
        String code,
        String name,
        String description,
        int displayOrder,
        boolean active,
        long version,
        Instant createdAt,
        Instant updatedAt
) {
    public static ServiceCategoryResponse from(ServiceCategoryEntity entity) {
        return new ServiceCategoryResponse(
                entity.getId(),
                entity.getCode(),
                entity.getName(),
                entity.getDescription(),
                entity.getDisplayOrder(),
                entity.isActive(),
                entity.getVersion(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }

    public record CatalogCache(List<ServiceCategoryResponse> items) {
    }
}
