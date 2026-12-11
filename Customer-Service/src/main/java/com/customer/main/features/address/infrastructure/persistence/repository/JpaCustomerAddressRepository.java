package com.customer.main.features.address.infrastructure.persistence.repository;

import com.customer.main.features.address.domain.enums.AddressType;
import com.customer.main.features.address.infrastructure.persistence.entity.CustomerAddressEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface JpaCustomerAddressRepository extends JpaRepository<CustomerAddressEntity, UUID> {

    boolean existsByCustomerIdAndActiveTrue(UUID customerId);

    boolean existsByCustomerIdAndActiveTrueAndDefaultAddressTrue(UUID customerId);

    Optional<CustomerAddressEntity> findByIdAndCustomerId(UUID addressId, UUID customerId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM CustomerAddressEntity a WHERE a.id = :addressId AND a.customerId = :customerId")
    Optional<CustomerAddressEntity> findByIdAndCustomerIdForUpdate(
            @Param("addressId") UUID addressId,
            @Param("customerId") UUID customerId
    );

    @Query("""
            SELECT a FROM CustomerAddressEntity a
            WHERE a.customerId = :customerId
              AND (:includeInactive = true OR a.active = true)
              AND (:hasType = false OR a.addressType = :addressType)
              AND (:hasCity = false OR LOWER(a.city) = :cityLower)
            ORDER BY a.defaultAddress DESC, a.updatedAt DESC, a.createdAt DESC
            """)
    List<CustomerAddressEntity> findFilteredAddresses(
            @Param("customerId") UUID customerId,
            @Param("includeInactive") boolean includeInactive,
            @Param("hasType") boolean hasType,
            @Param("addressType") AddressType addressType,
            @Param("hasCity") boolean hasCity,
            @Param("cityLower") String cityLower
    );

    Optional<CustomerAddressEntity> findFirstByCustomerIdAndActiveTrueAndIdNotOrderByUpdatedAtDescCreatedAtDesc(
            UUID customerId,
            UUID excludeAddressId
    );

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE CustomerAddressEntity a SET a.defaultAddress = false WHERE a.customerId = :customerId AND a.defaultAddress = true")
    int clearDefaultAddressForCustomer(@Param("customerId") UUID customerId);

    @Query(
            value = """
                    SELECT id, customer_id, label, address_type, line1, city, state, postal_code, country_code,
                           latitude, longitude, is_default,
                           (6371.0 * ACOS(LEAST(1.0, GREATEST(-1.0,
                               COS(RADIANS(:lat)) * COS(RADIANS(latitude)) * COS(RADIANS(longitude) - RADIANS(:lon))
                               + SIN(RADIANS(:lat)) * SIN(RADIANS(latitude))
                           )))) AS distance_km
                    FROM customer_addresses
                    WHERE active = TRUE
                      AND latitude BETWEEN :minLat AND :maxLat
                      AND longitude BETWEEN :minLon AND :maxLon
                      AND (6371.0 * ACOS(LEAST(1.0, GREATEST(-1.0,
                               COS(RADIANS(:lat)) * COS(RADIANS(latitude)) * COS(RADIANS(longitude) - RADIANS(:lon))
                               + SIN(RADIANS(:lat)) * SIN(RADIANS(latitude))
                           )))) <= :radiusKm
                    ORDER BY distance_km ASC
                    """,
            countQuery = """
                    SELECT COUNT(id)
                    FROM customer_addresses
                    WHERE active = TRUE
                      AND latitude BETWEEN :minLat AND :maxLat
                      AND longitude BETWEEN :minLon AND :maxLon
                      AND (6371.0 * ACOS(LEAST(1.0, GREATEST(-1.0,
                               COS(RADIANS(:lat)) * COS(RADIANS(latitude)) * COS(RADIANS(longitude) - RADIANS(:lon))
                               + SIN(RADIANS(:lat)) * SIN(RADIANS(latitude))
                           )))) <= :radiusKm
                    """,
            nativeQuery = true
    )
    Page<Object[]> findNearbyActiveAddresses(
            @Param("lat") double lat,
            @Param("lon") double lon,
            @Param("minLat") double minLat,
            @Param("maxLat") double maxLat,
            @Param("minLon") double minLon,
            @Param("maxLon") double maxLon,
            @Param("radiusKm") double radiusKm,
            Pageable pageable
    );
}
