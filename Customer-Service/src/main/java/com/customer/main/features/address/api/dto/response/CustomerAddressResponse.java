package com.customer.main.features.address.api.dto.response;

import com.customer.main.features.address.domain.enums.AddressType;
import com.customer.main.features.address.infrastructure.persistence.entity.CustomerAddressEntity;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Schema(name = "CustomerAddressResponse", description = "Stored customer address record")
public record CustomerAddressResponse(
        @Schema(description = "Address UUID", format = "uuid")
        UUID addressId,
        @Schema(description = "Owning customer UUID", format = "uuid")
        UUID customerId,
        @Schema(description = "Label", example = "Home", nullable = true)
        String label,
        @Schema(description = "Address type", example = "RESIDENTIAL")
        AddressType addressType,
        @Schema(description = "Street address line 1", example = "42 12th Main Road, HAL 2nd Stage")
        String line1,
        @Schema(description = "Street address line 2", nullable = true)
        String line2,
        @Schema(description = "City", example = "Bengaluru")
        String city,
        @Schema(description = "State", example = "Karnataka")
        String state,
        @Schema(description = "Postal code", example = "560038")
        String postalCode,
        @Schema(description = "ISO country code", example = "IN")
        String countryCode,
        @Schema(description = "WGS-84 latitude", example = "12.9716", nullable = true)
        Double latitude,
        @Schema(description = "WGS-84 longitude", example = "77.5946", nullable = true)
        Double longitude,
        @Schema(description = "True if this is the customer's default address", example = "true")
        boolean defaultAddress,
        @Schema(description = "Active indicator", example = "true")
        boolean active,
        @Schema(description = "Optimistic locking version", example = "1")
        long version,
        @Schema(description = "UTC creation timestamp")
        Instant createdAt,
        @Schema(description = "UTC last update timestamp")
        Instant updatedAt
) {
    public static CustomerAddressResponse from(CustomerAddressEntity entity) {
        return new CustomerAddressResponse(
                entity.getId(),
                entity.getCustomerId(),
                entity.getLabel(),
                entity.getAddressType(),
                entity.getLine1(),
                entity.getLine2(),
                entity.getCity(),
                entity.getState(),
                entity.getPostalCode(),
                entity.getCountryCode(),
                entity.getLatitude(),
                entity.getLongitude(),
                entity.isDefaultAddress(),
                entity.isActive(),
                entity.getVersion(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }

    public record AddressListCache(List<CustomerAddressResponse> items) {
    }
}
