package com.customer.main.features.address.api.dto.request;

import com.customer.main.features.address.domain.enums.AddressType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@Schema(name = "PatchCustomerAddressRequest", description = "Partial update payload for a customer address")
public record PatchCustomerAddressRequest(
        @Schema(description = "Address label", maxLength = 80, nullable = true)
        @Size(max = 80, message = "Label must not exceed 80 characters")
        String label,

        @Schema(description = "Address classification", nullable = true)
        AddressType addressType,

        @Schema(description = "Address line 1", maxLength = 200, nullable = true)
        @Size(max = 200, message = "Address line 1 must not exceed 200 characters")
        String line1,

        @Schema(description = "Address line 2", maxLength = 200, nullable = true)
        @Size(max = 200, message = "Address line 2 must not exceed 200 characters")
        String line2,

        @Schema(description = "City", maxLength = 100, nullable = true)
        @Size(max = 100, message = "City must not exceed 100 characters")
        String city,

        @Schema(description = "State", maxLength = 100, nullable = true)
        @Size(max = 100, message = "State must not exceed 100 characters")
        String state,

        @Schema(description = "Postal code", maxLength = 24, nullable = true)
        @Size(max = 24, message = "Postal code must not exceed 24 characters")
        String postalCode,

        @Schema(description = "2 or 3-letter ISO country code", nullable = true)
        @Pattern(regexp = "^[A-Za-z]{2,3}$", message = "Country code must be an ISO 2 or 3 letter code")
        String countryCode,

        @Schema(description = "WGS-84 latitude", nullable = true)
        Double latitude,

        @Schema(description = "WGS-84 longitude", nullable = true)
        Double longitude,

        @Schema(description = "Default address flag", nullable = true)
        Boolean defaultAddress,

        @Schema(description = "Active flag", nullable = true)
        Boolean active,

        @Schema(description = "Expected optimistic locking version", nullable = true)
        Long version
) {
}
