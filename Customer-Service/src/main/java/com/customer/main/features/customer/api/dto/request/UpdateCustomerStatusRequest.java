package com.customer.main.features.customer.api.dto.request;

import com.customer.main.features.customer.domain.enums.CustomerStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

@Schema(name = "UpdateCustomerStatusRequest", description = "Customer status lifecycle transition request")
public record UpdateCustomerStatusRequest(
        @Schema(description = "Target business customer status", example = "SUSPENDED", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "Target customer status is required")
        CustomerStatus status,

        @Schema(description = "Audit reason for status change", maxLength = 255, nullable = true)
        @Size(max = 255, message = "Reason must not exceed 255 characters")
        String reason,

        @Schema(description = "Expected optimistic locking version", nullable = true)
        Long version
) {
}
