package com.core.main.features.assignment.infrastructure.persistence.repository;

import com.core.main.features.assignment.infrastructure.persistence.entity.ProviderAvailabilityEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface JpaProviderAvailabilityRepository extends JpaRepository<ProviderAvailabilityEntity, UUID> {

    Optional<ProviderAvailabilityEntity> findByProviderId(UUID providerId);

    List<ProviderAvailabilityEntity> findAllByProviderIdIn(Collection<UUID> providerIds);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM ProviderAvailabilityEntity p WHERE p.providerId = :providerId")
    Optional<ProviderAvailabilityEntity> findByProviderIdForUpdate(@Param("providerId") UUID providerId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM ProviderAvailabilityEntity p WHERE p.providerId IN :providerIds ORDER BY p.providerId ASC")
    List<ProviderAvailabilityEntity> findAllByProviderIdInLockedOrderById(@Param("providerIds") Collection<UUID> providerIds);

    @Query(value = """
            SELECT pa.provider_id,
                   CASE
                       WHEN :hasCoords = TRUE AND pa.latitude IS NOT NULL AND pa.longitude IS NOT NULL THEN
                           (6371.0 * ACOS(LEAST(1.0, GREATEST(-1.0,
                               COS(RADIANS(:lat)) * COS(RADIANS(pa.latitude)) * COS(RADIANS(pa.longitude) - RADIANS(:lon))
                               + SIN(RADIANS(:lat)) * SIN(RADIANS(pa.latitude))
                           ))))
                       ELSE NULL
                   END AS distance_km,
                   pa.service_radius_km,
                   pa.active_assignment_count,
                   pa.max_concurrent_orders,
                   pa.rating
            FROM provider_availability pa
            WHERE pa.account_active = TRUE
              AND pa.available = TRUE
              AND pa.active_assignment_count < pa.max_concurrent_orders
              AND EXISTS (
                  SELECT 1 FROM provider_service_capabilities psc
                  WHERE psc.provider_id = pa.provider_id AND psc.service_id = :serviceId
              )
              AND (
                  :hasCoords = FALSE
                  OR (
                      pa.latitude IS NOT NULL AND pa.longitude IS NOT NULL
                      AND pa.latitude BETWEEN :minLat AND :maxLat
                      AND pa.longitude BETWEEN :minLon AND :maxLon
                      AND (6371.0 * ACOS(LEAST(1.0, GREATEST(-1.0,
                          COS(RADIANS(:lat)) * COS(RADIANS(pa.latitude)) * COS(RADIANS(pa.longitude) - RADIANS(:lon))
                          + SIN(RADIANS(:lat)) * SIN(RADIANS(pa.latitude))
                      )))) <= pa.service_radius_km
                  )
              )
              AND NOT EXISTS (
                  SELECT 1 FROM provider_assignments a
                  WHERE a.provider_id = pa.provider_id
                    AND a.status IN ('ASSIGNED', 'ACCEPTED', 'IN_PROGRESS')
                    AND a.scheduled_start_at < :windowEnd
                    AND a.scheduled_end_at > :windowStart
              )
            ORDER BY pa.active_assignment_count ASC, pa.rating DESC, pa.provider_id ASC
            """, nativeQuery = true)
    List<Object[]> findEligibleCandidatesRaw(
            @Param("serviceId") UUID serviceId,
            @Param("hasCoords") boolean hasCoords,
            @Param("lat") double lat,
            @Param("lon") double lon,
            @Param("minLat") double minLat,
            @Param("maxLat") double maxLat,
            @Param("minLon") double minLon,
            @Param("maxLon") double maxLon,
            @Param("windowStart") Instant windowStart,
            @Param("windowEnd") Instant windowEnd,
            Pageable pageable
    );
}
