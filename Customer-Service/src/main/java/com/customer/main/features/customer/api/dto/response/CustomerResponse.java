package com.customer.main.features.customer.api.dto.response;

import com.customer.main.features.customer.domain.enums.AccountLifecycleState;
import com.customer.main.features.customer.domain.enums.CustomerStatus;
import com.customer.main.features.customer.domain.enums.CustomerType;
import com.customer.main.features.customer.infrastructure.persistence.entity.CustomerEntity;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.UUID;

@Schema(name = "CustomerResponse", description = "Full customer business record")
public record CustomerResponse(
        @Schema(description = "Customer UUID", format = "uuid")
        UUID customerId,
        @Schema(description = "Linked Auth user UUID if registered account", format = "uuid", nullable = true)
        UUID authUserId,
        @Schema(description = "Linked User profile UUID", format = "uuid", nullable = true)
        UUID userProfileId,
        @Schema(description = "Unique generated customer code", example = "CUS-2026-0001")
        String customerCode,
        @Schema(description = "Customer category", example = "INDIVIDUAL")
        CustomerType customerType,
        @Schema(description = "Customer full name", example = "Ananya Verma")
        String fullName,
        @Schema(description = "Company name", nullable = true)
        String companyName,
        @Schema(description = "Contact email", format = "email", nullable = true)
        String email,
        @Schema(description = "Contact phone number", nullable = true)
        String phoneNumber,
        @Schema(description = "Customer business status", example = "ACTIVE")
        CustomerStatus status,
        @Schema(description = "Synchronized Auth account state", example = "ACTIVE")
        AccountLifecycleState accountStatus,
        @Schema(description = "Profile completion status flag", example = "true")
        boolean profileCompleted,
        @Schema(description = "Preferred language", example = "en-IN", nullable = true)
        String preferredLanguage,
        @Schema(description = "Marketing opt-in consent", example = "false")
        boolean marketingOptIn,
        @Schema(description = "Whether primary customer record for linked Auth account", example = "true")
        boolean primaryForAccount,
        @Schema(description = "Notes", nullable = true)
        String notes,
        @Schema(description = "Optimistic locking version", example = "1")
        long version,
        @Schema(description = "UTC creation timestamp")
        Instant createdAt,
        @Schema(description = "UTC last update timestamp")
        Instant updatedAt
) {
    public static CustomerResponse from(CustomerEntity entity) {
        return new CustomerResponse(
                entity.getId(),
                entity.getAuthUserId(),
                entity.getUserProfileId(),
                entity.getCustomerCode(),
                entity.getCustomerType(),
                entity.getFullName(),
                entity.getCompanyName(),
                entity.getEmail(),
                entity.getPhoneNumber(),
                entity.getStatus(),
                entity.getAccountStatus(),
                entity.isProfileCompleted(),
                entity.getPreferredLanguage(),
                entity.isMarketingOptIn(),
                entity.isPrimaryForAccount(),
                entity.getNotes(),
                entity.getVersion(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }
}
