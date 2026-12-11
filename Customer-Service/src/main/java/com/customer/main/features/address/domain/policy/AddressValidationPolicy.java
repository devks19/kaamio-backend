package com.customer.main.features.address.domain.policy;

import com.customer.main.shared.exception.ErrorCode;
import com.customer.main.shared.exception.ValidationException;

/**
 * Validates customer address geographic coordinates and spatial search bounds.
 */
public final class AddressValidationPolicy {

    private static final double EARTH_RADIUS_KM = 6371.0;

    private AddressValidationPolicy() {
    }

    public static void validateCoordinates(Double latitude, Double longitude) {
        if (latitude == null && longitude == null) {
            return;
        }
        if (latitude == null || longitude == null) {
            throw new ValidationException(
                    ErrorCode.INVALID_COORDINATES,
                    "Both latitude and longitude must be provided together"
            );
        }
        if (Double.isNaN(latitude) || Double.isInfinite(latitude) || latitude < -90.0 || latitude > 90.0) {
            throw new ValidationException(
                    ErrorCode.INVALID_COORDINATES,
                    "Latitude must be between -90.0 and 90.0"
            );
        }
        if (Double.isNaN(longitude) || Double.isInfinite(longitude) || longitude < -180.0 || longitude > 180.0) {
            throw new ValidationException(
                    ErrorCode.INVALID_COORDINATES,
                    "Longitude must be between -180.0 and 180.0"
            );
        }
    }

    public static BoundingBox computeBoundingBox(double latitude, double longitude, double radiusKm) {
        validateCoordinates(latitude, longitude);
        if (Double.isNaN(radiusKm) || Double.isInfinite(radiusKm) || radiusKm < 0.1 || radiusKm > 500.0) {
            throw new ValidationException(
                    ErrorCode.INVALID_COORDINATES,
                    "Search radiusKm must be between 0.1 and 500.0 km"
            );
        }

        double latDelta = Math.toDegrees(radiusKm / EARTH_RADIUS_KM);
        double minLat = Math.max(-90.0, latitude - latDelta);
        double maxLat = Math.min(90.0, latitude + latDelta);

        double cosLat = Math.cos(Math.toRadians(latitude));
        double lonDelta = Math.abs(cosLat) < 1e-6
                ? 180.0
                : Math.min(180.0, Math.toDegrees(radiusKm / (EARTH_RADIUS_KM * cosLat)));
        double minLon = Math.max(-180.0, longitude - lonDelta);
        double maxLon = Math.min(180.0, longitude + lonDelta);

        return new BoundingBox(minLat, maxLat, minLon, maxLon);
    }

    public record BoundingBox(double minLat, double maxLat, double minLon, double maxLon) {
    }
}
