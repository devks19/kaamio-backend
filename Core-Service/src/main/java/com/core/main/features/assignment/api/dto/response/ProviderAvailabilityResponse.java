package com.core.main.features.assignment.api.dto.response;

import com.core.main.features.assignment.domain.enums.ProviderSourceType;
import com.core.main.features.assignment.infrastructure.persistence.entity.ProviderAvailabilityEntity;

import java.math.BigDecimal;
import java.util.Set;
import java.util.UUID;

public record ProviderAvailabilityResponse(
        UUID providerId,
        ProviderSourceType sourceType,
        String providerCode,
        String displayName,
        boolean accountActive,
        boolean available,
        Double latitude,
        Double longitude,
        double serviceRadiusKm,
        int activeAssignmentCount,
        int maxConcurrentOrders,
        BigDecimal rating,
        Set<UUID> capableServiceIds,
        long version
) {
    public static ProviderAvailabilityResponse from(ProviderAvailabilityEntity entity, Set<UUID> capableServiceIds) {
        return new ProviderAvailabilityResponse(
                entity.getProviderId(),
                entity.getSourceType(),
                entity.getProviderCode(),
                entity.getDisplayName(),
                entity.isAccountActive(),
                entity.isAvailable(),
                entity.getLatitude(),
                entity.getLongitude(),
                entity.getServiceRadiusKm(),
                entity.getActiveAssignmentCount(),
                entity.getMaxConcurrentOrders(),
                entity.getRating(),
                capableServiceIds,
                entity.getVersion()
        );
    }
}
