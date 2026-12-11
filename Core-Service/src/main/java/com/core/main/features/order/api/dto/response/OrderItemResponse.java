package com.core.main.features.order.api.dto.response;

import com.core.main.features.catalog.domain.enums.PricingModel;
import com.core.main.features.order.infrastructure.persistence.entity.OrderItemEntity;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record OrderItemResponse(
        UUID itemId,
        UUID orderId,
        UUID serviceId,
        String serviceCodeSnapshot,
        String serviceNameSnapshot,
        PricingModel pricingModelSnapshot,
        int pricingVersionSnapshot,
        String currency,
        BigDecimal quantity,
        BigDecimal basePriceSnapshot,
        BigDecimal unitPriceSnapshot,
        BigDecimal subtotalAmount,
        BigDecimal platformFeeAmount,
        BigDecimal taxAmount,
        BigDecimal totalAmount,
        String notes,
        Instant createdAt,
        Instant updatedAt
) {
    public static OrderItemResponse from(OrderItemEntity entity) {
        return new OrderItemResponse(
                entity.getId(),
                entity.getOrderId(),
                entity.getServiceId(),
                entity.getServiceCodeSnapshot(),
                entity.getServiceNameSnapshot(),
                entity.getPricingModelSnapshot(),
                entity.getPricingVersionSnapshot(),
                entity.getCurrency(),
                entity.getQuantity(),
                entity.getBasePriceSnapshot(),
                entity.getUnitPriceSnapshot(),
                entity.getSubtotalAmount(),
                entity.getPlatformFeeAmount(),
                entity.getTaxAmount(),
                entity.getTotalAmount(),
                entity.getNotes(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }
}
