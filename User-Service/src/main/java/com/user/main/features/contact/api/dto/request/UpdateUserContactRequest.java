package com.user.main.features.contact.api.dto.request;

import com.user.main.features.contact.domain.enums.ContactChannel;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@Schema(name = "UpdateUserContactRequest", description = "Update payload for user contact numbers and city/region information")
public record UpdateUserContactRequest(
        @Schema(description = "Primary E.164 phone number", example = "+919876543210", maxLength = 24, nullable = true)
        @Size(max = 24, message = "Primary phone must not exceed 24 characters")
        @Pattern(regexp = "^(|\\+?[1-9]\\d{6,14})$", message = "Primary phone must be a valid E.164 phone number")
        String primaryPhone,

        @Schema(description = "Secondary contact email", example = "backup.aarav@kaamio.com", format = "email", maxLength = 255, nullable = true)
        @Email(message = "Secondary email must be valid")
        @Size(max = 255, message = "Secondary email must not exceed 255 characters")
        String secondaryEmail,

        @Schema(description = "Secondary E.164 phone number", example = "+919811122233", maxLength = 24, nullable = true)
        @Size(max = 24, message = "Secondary phone must not exceed 24 characters")
        @Pattern(regexp = "^(|\\+?[1-9]\\d{6,14})$", message = "Secondary phone must be a valid E.164 phone number")
        String secondaryPhone,

        @Schema(description = "Preferred channel for communication", example = "EMAIL", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "Preferred contact channel is required")
        ContactChannel preferredContactChannel,

        @Schema(description = "City name", example = "Bengaluru", maxLength = 100, nullable = true)
        @Size(max = 100, message = "City must not exceed 100 characters")
        String city,

        @Schema(description = "State or region", example = "Karnataka", maxLength = 100, nullable = true)
        @Size(max = 100, message = "State/region must not exceed 100 characters")
        String stateRegion,

        @Schema(description = "2-letter ISO-3166 country code", example = "IN", nullable = true)
        @Pattern(regexp = "^(|[A-Za-z]{2})$", message = "Country code must be a 2-letter ISO code")
        String countryCode,

        @Schema(description = "Postal or PIN code", example = "560001", maxLength = 20, nullable = true)
        @Size(max = 20, message = "Postal code must not exceed 20 characters")
        String postalCode,

        @Schema(description = "Expected optimistic locking version", example = "1", nullable = true)
        Long expectedVersion
) {
}
