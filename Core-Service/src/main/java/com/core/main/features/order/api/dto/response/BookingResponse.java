package com.core.main.features.order.api.dto.response;

import com.core.main.features.catalog.domain.enums.PricingModel;
import com.core.main.features.order.domain.enums.BookingStatus;
import com.core.main.features.order.domain.enums.OrderStatus;
import com.core.main.features.order.infrastructure.persistence.entity.BookingEntity;
import com.core.main.features.order.infrastructure.persistence.entity.OrderEntity;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record BookingResponse(
        UUID bookingId,
        String bookingCode,
        UUID orderId,
        String orderNumber,
        UUID serviceRequestId,
        UUID customerId,
        UUID addressId,
        UUID serviceId,
        String serviceNameSnapshot,
        BookingStatus status,
        OrderStatus orderStatus,
        Instant scheduledStartAt,
        Instant scheduledEndAt,
        PricingSnapshotSummary pricing,
        String cancellationReason,
        Instant confirmedAt,
        Instant cancelledAt,
        long version,
        Instant createdAt,
        Instant updatedAt
) {
    public static BookingResponse from(BookingEntity booking, OrderEntity order) {
        PricingSnapshotSummary pricing = new PricingSnapshotSummary(
                order.getPricingModelSnapshot(),
                order.getPricingVersionSnapshot(),
                order.getCurrency(),
                order.getQuantity(),
                order.getBasePriceSnapshot(),
                order.getUnitPriceSnapshot(),
                order.getSubtotalAmount(),
                order.getPlatformFeeAmount(),
                order.getTaxAmount(),
                order.getTotalAmount()
        );
        return new BookingResponse(
                booking.getId(),
                booking.getBookingCode(),
                order.getId(),
                order.getOrderNumber(),
                booking.getServiceRequestId(),
                booking.getCustomerId(),
                booking.getAddressId(),
                booking.getServiceId(),
                order.getServiceNameSnapshot(),
                booking.getStatus(),
                order.getStatus(),
                booking.getScheduledStartAt(),
                booking.getScheduledEndAt(),
                pricing,
                booking.getCancellationReason(),
                booking.getConfirmedAt(),
                booking.getCancelledAt(),
                booking.getVersion(),
                booking.getCreatedAt(),
                booking.getUpdatedAt()
        );
    }

    public record PricingSnapshotSummary(
            PricingModel pricingModel,
            int pricingVersion,
            String currency,
            BigDecimal quantity,
            BigDecimal basePrice,
            BigDecimal unitPrice,
            BigDecimal subtotalAmount,
            BigDecimal platformFeeAmount,
            BigDecimal taxAmount,
            BigDecimal totalAmount
    ) {
    }
}
