package com.customer.main.features.customer.api.dto.request;

import com.customer.main.features.customer.domain.enums.CustomerStatus;
import com.customer.main.features.customer.domain.enums.CustomerType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.UUID;

@Schema(name = "CreateCustomerRequest", description = "Request payload to register a linked or guest customer record")
public record CreateCustomerRequest(
        @Schema(description = "Linked Auth Service user UUID (omit for guest customers)", format = "uuid", nullable = true)
        UUID authUserId,

        @Schema(description = "Customer segment category", example = "INDIVIDUAL", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "Customer type is required")
        CustomerType customerType,

        @Schema(description = "Customer full name or primary contact name", example = "Ananya Verma", minLength = 2, maxLength = 160, requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "Full name is required")
        @Size(min = 2, max = 160, message = "Full name must be between 2 and 160 characters")
        String fullName,

        @Schema(description = "Company or household business name", example = "Verma Enterprises", maxLength = 160, nullable = true)
        @Size(max = 160, message = "Company name must not exceed 160 characters")
        String companyName,

        @Schema(description = "Customer contact email", example = "ananya.verma@kaamio.com", format = "email", maxLength = 255, nullable = true)
        @Email(message = "Email must be valid")
        @Size(max = 255, message = "Email must not exceed 255 characters")
        String email,

        @Schema(description = "Contact phone number", example = "+919876543211", nullable = true)
        @Pattern(regexp = "^$|^[+]?[0-9\\-()\\s]{7,25}$", message = "Phone number format is invalid")
        String phoneNumber,

        @Schema(description = "Initial business status (admin override)", example = "ACTIVE", nullable = true)
        CustomerStatus status,

        @Schema(description = "Preferred language tag", example = "en-IN", nullable = true)
        @Pattern(regexp = "^[A-Za-z]{2,8}(-[A-Za-z0-9]{2,8})?$", message = "Preferred language must be a valid language tag")
        String preferredLanguage,

        @Schema(description = "Marketing opt-in consent flag", example = "false", nullable = true)
        Boolean marketingOptIn,

        @Schema(description = "Mark as primary customer profile for the linked Auth account", example = "true", nullable = true)
        Boolean primaryForAccount,

        @Schema(description = "Internal customer notes", maxLength = 500, nullable = true)
        @Size(max = 500, message = "Notes must not exceed 500 characters")
        String notes
) {
}
