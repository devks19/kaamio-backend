package com.core.main.features.assignment.api.dto.response;

import com.core.main.features.assignment.domain.enums.ProviderSourceType;

import java.math.BigDecimal;
import java.util.UUID;

public record ProviderDiscoveryResponse(
        UUID providerId,
        String providerCode,
        String displayName,
        ProviderSourceType sourceType,
        Double distanceKm,
        double serviceRadiusKm,
        int activeAssignmentCount,
        int maxConcurrentOrders,
        BigDecimal rating,
        BigDecimal score
) {
}
