package com.customer.main.features.address.api.dto.response;

import com.customer.main.features.address.domain.enums.AddressType;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.UUID;

@Schema(name = "NearbyAddressResponse", description = "Geolocation proximity search result ordered by distance")
public record NearbyAddressResponse(
        @Schema(description = "Address UUID", format = "uuid")
        UUID addressId,
        @Schema(description = "Customer UUID", format = "uuid")
        UUID customerId,
        @Schema(description = "Label", nullable = true)
        String label,
        @Schema(description = "Address classification", example = "RESIDENTIAL")
        AddressType addressType,
        @Schema(description = "Address line 1")
        String line1,
        @Schema(description = "City", example = "Bengaluru")
        String city,
        @Schema(description = "State", example = "Karnataka")
        String state,
        @Schema(description = "Postal code", example = "560038")
        String postalCode,
        @Schema(description = "Country code", example = "IN")
        String countryCode,
        @Schema(description = "Latitude", example = "12.9716")
        double latitude,
        @Schema(description = "Longitude", example = "77.5946")
        double longitude,
        @Schema(description = "Default address indicator", example = "true")
        boolean defaultAddress,
        @Schema(description = "Distance in kilometers from query point", example = "1.42")
        double distanceKm
) {
}
