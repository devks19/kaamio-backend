package com.core.main.features.order.api.dto.response;

import com.core.main.features.order.domain.enums.OrderStatus;
import com.core.main.features.order.infrastructure.persistence.entity.OrderStatusHistoryEntity;

import java.time.Instant;
import java.util.UUID;

public record OrderStatusHistoryResponse(
        UUID historyId,
        UUID orderId,
        OrderStatus previousStatus,
        OrderStatus newStatus,
        String reason,
        UUID changedBy,
        Instant changedAt
) {
    public static OrderStatusHistoryResponse from(OrderStatusHistoryEntity entity) {
        return new OrderStatusHistoryResponse(
                entity.getId(),
                entity.getOrderId(),
                entity.getPreviousStatus(),
                entity.getNewStatus(),
                entity.getReason(),
                entity.getChangedBy(),
                entity.getChangedAt()
        );
    }
}
