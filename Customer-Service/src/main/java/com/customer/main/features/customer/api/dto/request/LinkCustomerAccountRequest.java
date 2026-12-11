package com.customer.main.features.customer.api.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

@Schema(name = "LinkCustomerAccountRequest", description = "Request payload to associate a customer record with an Auth Service identity")
public record LinkCustomerAccountRequest(
        @Schema(description = "Auth Service user UUID to link", format = "uuid", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "authUserId is required")
        UUID authUserId,

        @Schema(description = "Promote as primary customer profile for this account", example = "true", nullable = true)
        Boolean primaryForAccount,

        @Schema(description = "Audit reason for account linking", maxLength = 255, nullable = true)
        @Size(max = 255, message = "Reason must not exceed 255 characters")
        String reason
) {
}
