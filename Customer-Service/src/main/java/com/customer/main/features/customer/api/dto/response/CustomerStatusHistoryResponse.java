package com.customer.main.features.customer.api.dto.response;

import com.customer.main.features.customer.domain.enums.CustomerHistoryAction;
import com.customer.main.features.customer.infrastructure.persistence.entity.CustomerStatusHistoryEntity;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.UUID;

@Schema(name = "CustomerStatusHistoryResponse", description = "Audit entry recording customer status or linkage mutations")
public record CustomerStatusHistoryResponse(
        @Schema(description = "History UUID", format = "uuid")
        UUID historyId,
        @Schema(description = "Customer UUID", format = "uuid")
        UUID customerId,
        @Schema(description = "Audit action type", example = "STATUS_CHANGED")
        CustomerHistoryAction action,
        @Schema(description = "Previous value", nullable = true)
        String previousValue,
        @Schema(description = "New value", nullable = true)
        String newValue,
        @Schema(description = "Optional reason", nullable = true)
        String reason,
        @Schema(description = "Actor Auth UUID", format = "uuid", nullable = true)
        UUID changedBy,
        @Schema(description = "UTC change timestamp")
        Instant changedAt
) {
    public static CustomerStatusHistoryResponse from(CustomerStatusHistoryEntity entity) {
        return new CustomerStatusHistoryResponse(
                entity.getId(),
                entity.getCustomerId(),
                entity.getAction(),
                entity.getPreviousValue(),
                entity.getNewValue(),
                entity.getReason(),
                entity.getChangedBy(),
                entity.getChangedAt()
        );
    }
}
