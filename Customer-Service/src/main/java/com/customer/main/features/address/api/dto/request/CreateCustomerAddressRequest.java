package com.customer.main.features.address.api.dto.request;

import com.customer.main.features.address.domain.enums.AddressType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@Schema(name = "CreateCustomerAddressRequest", description = "Request payload to add a customer service/billing address")
public record CreateCustomerAddressRequest(
        @Schema(description = "Friendly address label", example = "Home", maxLength = 80, nullable = true)
        @Size(max = 80, message = "Label must not exceed 80 characters")
        String label,

        @Schema(description = "Address classification", example = "RESIDENTIAL", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "Address type is required")
        AddressType addressType,

        @Schema(description = "Primary street address line", example = "42 12th Main Road, HAL 2nd Stage", maxLength = 200, requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "Address line 1 is required")
        @Size(max = 200, message = "Address line 1 must not exceed 200 characters")
        String line1,

        @Schema(description = "Secondary apartment/landmark line", example = "Apt 304", maxLength = 200, nullable = true)
        @Size(max = 200, message = "Address line 2 must not exceed 200 characters")
        String line2,

        @Schema(description = "City name", example = "Bengaluru", maxLength = 100, requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "City is required")
        @Size(max = 100, message = "City must not exceed 100 characters")
        String city,

        @Schema(description = "State or province", example = "Karnataka", maxLength = 100, requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "State is required")
        @Size(max = 100, message = "State must not exceed 100 characters")
        String state,

        @Schema(description = "Postal / ZIP / PIN code", example = "560038", maxLength = 24, requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "Postal code is required")
        @Size(max = 24, message = "Postal code must not exceed 24 characters")
        String postalCode,

        @Schema(description = "2 or 3-letter ISO country code", example = "IN", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "Country code is required")
        @Pattern(regexp = "^[A-Za-z]{2,3}$", message = "Country code must be an ISO 2 or 3 letter code")
        String countryCode,

        @Schema(description = "WGS-84 latitude (-90 to 90)", example = "12.9716", nullable = true)
        Double latitude,

        @Schema(description = "WGS-84 longitude (-180 to 180)", example = "77.5946", nullable = true)
        Double longitude,

        @Schema(description = "Set as customer's default address", example = "true", nullable = true)
        Boolean defaultAddress
) {
}
