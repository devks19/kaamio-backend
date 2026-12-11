package com.core.main.features.assignment.api.dto.response;

import com.core.main.features.assignment.domain.enums.AssignmentStatus;
import com.core.main.features.assignment.infrastructure.persistence.entity.ProviderAssignmentEntity;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record ProviderAssignmentResponse(
        UUID assignmentId,
        UUID orderId,
        UUID providerId,
        AssignmentStatus status,
        BigDecimal score,
        Double distanceKm,
        Instant scheduledStartAt,
        Instant scheduledEndAt,
        UUID assignedBy,
        String notes,
        Instant respondedAt,
        long version,
        Instant createdAt
) {
    public static ProviderAssignmentResponse from(ProviderAssignmentEntity entity) {
        return new ProviderAssignmentResponse(
                entity.getId(),
                entity.getOrderId(),
                entity.getProviderId(),
                entity.getStatus(),
                entity.getScore(),
                entity.getDistanceKm(),
                entity.getScheduledStartAt(),
                entity.getScheduledEndAt(),
                entity.getAssignedBy(),
                entity.getNotes(),
                entity.getRespondedAt(),
                entity.getVersion(),
                entity.getCreatedAt()
        );
    }
}
