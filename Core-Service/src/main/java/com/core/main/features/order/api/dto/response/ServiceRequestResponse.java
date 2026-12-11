package com.core.main.features.order.api.dto.response;

import com.core.main.features.order.domain.enums.RequestStatus;
import com.core.main.features.order.infrastructure.persistence.entity.ServiceRequestEntity;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record ServiceRequestResponse(
        UUID requestId,
        String requestNumber,
        UUID customerId,
        UUID authUserId,
        UUID addressId,
        UUID serviceId,
        String serviceNameSnapshot,
        RequestStatus status,
        BigDecimal requestedQuantity,
        BigDecimal proposedQuoteAmount,
        String currency,
        Instant preferredStartAt,
        Instant preferredEndAt,
        Double serviceLatitude,
        Double serviceLongitude,
        String notes,
        long version,
        Instant createdAt,
        Instant updatedAt
) {
    public static ServiceRequestResponse from(ServiceRequestEntity entity) {
        return new ServiceRequestResponse(
                entity.getId(),
                entity.getRequestNumber(),
                entity.getCustomerId(),
                entity.getAuthUserId(),
                entity.getAddressId(),
                entity.getServiceId(),
                entity.getServiceNameSnapshot(),
                entity.getStatus(),
                entity.getRequestedQuantity(),
                entity.getProposedQuoteAmount(),
                entity.getCurrency(),
                entity.getPreferredStartAt(),
                entity.getPreferredEndAt(),
                entity.getServiceLatitude(),
                entity.getServiceLongitude(),
                entity.getNotes(),
                entity.getVersion(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }
}
