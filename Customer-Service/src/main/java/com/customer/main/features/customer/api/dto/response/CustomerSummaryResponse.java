package com.customer.main.features.customer.api.dto.response;

import com.customer.main.features.customer.domain.enums.AccountLifecycleState;
import com.customer.main.features.customer.domain.enums.CustomerStatus;
import com.customer.main.features.customer.domain.enums.CustomerType;
import com.customer.main.features.customer.infrastructure.persistence.entity.CustomerEntity;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.UUID;

@Schema(name = "CustomerSummaryResponse", description = "Compact customer summary returned by paginated search queries")
public record CustomerSummaryResponse(
        @Schema(description = "Customer UUID", format = "uuid")
        UUID customerId,
        @Schema(description = "Linked Auth user UUID", format = "uuid", nullable = true)
        UUID authUserId,
        @Schema(description = "Customer code", example = "CUS-2026-0001")
        String customerCode,
        @Schema(description = "Customer type", example = "INDIVIDUAL")
        CustomerType customerType,
        @Schema(description = "Full name", example = "Ananya Verma")
        String fullName,
        @Schema(description = "Company name", nullable = true)
        String companyName,
        @Schema(description = "Email", format = "email", nullable = true)
        String email,
        @Schema(description = "Phone number", nullable = true)
        String phoneNumber,
        @Schema(description = "Customer status", example = "ACTIVE")
        CustomerStatus status,
        @Schema(description = "Synchronized Auth account state", example = "ACTIVE")
        AccountLifecycleState accountStatus,
        @Schema(description = "Profile completion status", example = "true")
        boolean profileCompleted,
        @Schema(description = "Primary record indicator", example = "true")
        boolean primaryForAccount
) {
    public static CustomerSummaryResponse from(CustomerEntity entity) {
        return new CustomerSummaryResponse(
                entity.getId(),
                entity.getAuthUserId(),
                entity.getCustomerCode(),
                entity.getCustomerType(),
                entity.getFullName(),
                entity.getCompanyName(),
                entity.getEmail(),
                entity.getPhoneNumber(),
                entity.getStatus(),
                entity.getAccountStatus(),
                entity.isProfileCompleted(),
                entity.isPrimaryForAccount()
        );
    }
}
