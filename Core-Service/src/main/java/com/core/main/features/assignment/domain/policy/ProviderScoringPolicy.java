package com.core.main.features.assignment.domain.policy;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Transparent, deterministic provider scoring and tie-breaking strategy.
 * Complexity: O(k log k) over the pre-filtered top-k (k <= 20) database candidate slice.
 */
public final class ProviderScoringPolicy {

    private static final double EARTH_RADIUS_KM = 6371.0;

    private ProviderScoringPolicy() {
    }

    public static List<RankedProvider> rankCandidates(List<CandidateInput> candidates) {
        return candidates.stream()
                .map(c -> new RankedProvider(c.providerId(), computeScore(c), c.distanceKm()))
                .sorted(Comparator
                        .comparing(RankedProvider::score, Comparator.reverseOrder())
                        .thenComparing(r -> r.providerId().toString()))
                .toList();
    }

    public static BigDecimal computeScore(CandidateInput c) {
        double proximityScore = c.distanceKm() == null
                ? 0.5
                : Math.max(0.0, 1.0 - (c.distanceKm() / Math.max(c.serviceRadiusKm(), 1.0)));

        double loadScore = Math.max(0.0, 1.0 - ((double) c.activeAssignmentCount() / Math.max(c.maxConcurrentOrders(), 1)));
        double ratingScore = Math.min(Math.max(c.rating(), 0.0) / 5.0, 1.0);

        double raw = (0.50 * proximityScore) + (0.30 * loadScore) + (0.20 * ratingScore);
        return BigDecimal.valueOf(raw).setScale(4, RoundingMode.HALF_UP);
    }

    public static Double[] computeBoundingBox(Double lat, Double lon, double maxSearchRadiusKm) {
        if (lat == null || lon == null) {
            return new Double[]{-90.0, 90.0, -180.0, 180.0};
        }
        double latDelta = Math.toDegrees(maxSearchRadiusKm / EARTH_RADIUS_KM);
        double minLat = Math.max(-90.0, lat - latDelta);
        double maxLat = Math.min(90.0, lat + latDelta);
        double cosLat = Math.cos(Math.toRadians(lat));
        double lonDelta = Math.abs(cosLat) < 1e-6
                ? 180.0
                : Math.min(180.0, Math.toDegrees(maxSearchRadiusKm / (EARTH_RADIUS_KM * cosLat)));
        double minLon = Math.max(-180.0, lon - lonDelta);
        double maxLon = Math.min(180.0, lon + lonDelta);
        return new Double[]{minLat, maxLat, minLon, maxLon};
    }

    public record CandidateInput(
            UUID providerId,
            Double distanceKm,
            double serviceRadiusKm,
            int activeAssignmentCount,
            int maxConcurrentOrders,
            double rating
    ) {
    }

    public record RankedProvider(
            UUID providerId,
            BigDecimal score,
            Double distanceKm
    ) {
    }
}
