package com.core.main.features.order.infrastructure.persistence.repository;

import com.core.main.features.order.domain.enums.BookingStatus;
import com.core.main.features.order.infrastructure.persistence.entity.BookingEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface JpaBookingRepository extends JpaRepository<BookingEntity, UUID> {

    boolean existsByIdAndAuthUserId(UUID bookingId, UUID authUserId);

    boolean existsByServiceRequestId(UUID serviceRequestId);

    @Query("""
            SELECT CASE WHEN COUNT(b.id) > 0 THEN true ELSE false END
            FROM BookingEntity b
            WHERE b.customerId = :customerId
              AND b.status IN ('REQUESTED', 'CONFIRMED')
              AND b.scheduledStartAt < :windowEnd
              AND b.scheduledEndAt > :windowStart
            """)
    boolean hasCustomerOverlappingBooking(
            @Param("customerId") UUID customerId,
            @Param("windowStart") Instant windowStart,
            @Param("windowEnd") Instant windowEnd
    );

    @Query("""
            SELECT b.id FROM BookingEntity b
            WHERE b.status = 'REQUESTED'
              AND b.expiresAt IS NOT NULL
              AND b.expiresAt <= :cutoff
            ORDER BY b.expiresAt ASC
            """)
    List<UUID> findOverdueBookingIds(@Param("cutoff") Instant cutoff, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT b FROM BookingEntity b WHERE b.id = :bookingId")
    Optional<BookingEntity> findByIdForUpdate(@Param("bookingId") UUID bookingId);

    @Query(value = "SELECT nextval('booking_code_seq')", nativeQuery = true)
    Long nextBookingSequence();

    @Query("""
            SELECT b FROM BookingEntity b
            WHERE (:hasAuthUser = false OR b.authUserId = :authUserId)
              AND (:hasCustomer = false OR b.customerId = :customerId)
              AND (:hasStatus = false OR b.status = :status)
            """)
    Page<BookingEntity> searchBookings(
            @Param("hasAuthUser") boolean hasAuthUser,
            @Param("authUserId") UUID authUserId,
            @Param("hasCustomer") boolean hasCustomer,
            @Param("customerId") UUID customerId,
            @Param("hasStatus") boolean hasStatus,
            @Param("status") BookingStatus status,
            Pageable pageable
    );
}
