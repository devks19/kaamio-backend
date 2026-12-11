package com.core.main.features.order.api.dto.response;

import com.core.main.features.catalog.domain.enums.PricingModel;
import com.core.main.features.order.domain.enums.OrderStatus;
import com.core.main.features.order.domain.enums.PaymentStatus;
import com.core.main.features.order.infrastructure.persistence.entity.OrderEntity;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record OrderResponse(
        UUID orderId,
        String orderNumber,
        UUID bookingId,
        UUID customerId,
        UUID authUserId,
        UUID addressId,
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
        OrderStatus status,
        PaymentStatus paymentStatus,
        UUID assignedProviderId,
        Double serviceLatitude,
        Double serviceLongitude,
        long version,
        Instant createdAt,
        Instant updatedAt,
        List<OrderItemResponse> items
) {
    public static OrderResponse from(OrderEntity entity) {
        return from(entity, List.of());
    }

    public static OrderResponse from(OrderEntity entity, List<OrderItemResponse> items) {
        return new OrderResponse(
                entity.getId(),
                entity.getOrderNumber(),
                entity.getBookingId(),
                entity.getCustomerId(),
                entity.getAuthUserId(),
                entity.getAddressId(),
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
                entity.getStatus(),
                entity.getPaymentStatus(),
                entity.getAssignedProviderId(),
                entity.getServiceLatitude(),
                entity.getServiceLongitude(),
                entity.getVersion(),
                entity.getCreatedAt(),
                entity.getUpdatedAt(),
                items != null ? items : List.of()
        );
    }
}
