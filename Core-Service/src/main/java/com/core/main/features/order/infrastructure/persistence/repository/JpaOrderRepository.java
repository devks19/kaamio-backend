package com.core.main.features.order.infrastructure.persistence.repository;

import com.core.main.features.order.domain.enums.OrderStatus;
import com.core.main.features.order.domain.enums.PaymentStatus;
import com.core.main.features.order.infrastructure.persistence.entity.OrderEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface JpaOrderRepository extends JpaRepository<OrderEntity, UUID> {

    boolean existsByIdAndAuthUserId(UUID orderId, UUID authUserId);

    @Query("SELECT CASE WHEN COUNT(o.id) > 0 THEN true ELSE false END FROM OrderEntity o WHERE o.id = :orderId AND (o.authUserId = :userId OR o.assignedProviderId = :userId)")
    boolean isOwnedByCustomerOrProvider(@Param("orderId") UUID orderId, @Param("userId") UUID userId);

    Optional<OrderEntity> findByBookingId(UUID bookingId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM OrderEntity o WHERE o.id = :orderId")
    Optional<OrderEntity> findByIdForUpdate(@Param("orderId") UUID orderId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM OrderEntity o WHERE o.bookingId = :bookingId")
    Optional<OrderEntity> findByBookingIdForUpdate(@Param("bookingId") UUID bookingId);

    @Query(value = "SELECT nextval('order_number_seq')", nativeQuery = true)
    Long nextOrderSequence();

    @Query("""
            SELECT o FROM OrderEntity o
            WHERE (:hasAuthUser = false OR o.authUserId = :authUserId)
              AND (:hasCustomer = false OR o.customerId = :customerId)
              AND (:hasProvider = false OR o.assignedProviderId = :providerId)
              AND (:hasStatus = false OR o.status = :status)
              AND (:hasPaymentStatus = false OR o.paymentStatus = :paymentStatus)
            """)
    Page<OrderEntity> searchOrders(
            @Param("hasAuthUser") boolean hasAuthUser,
            @Param("authUserId") UUID authUserId,
            @Param("hasCustomer") boolean hasCustomer,
            @Param("customerId") UUID customerId,
            @Param("hasProvider") boolean hasProvider,
            @Param("providerId") UUID providerId,
            @Param("hasStatus") boolean hasStatus,
            @Param("status") OrderStatus status,
            @Param("hasPaymentStatus") boolean hasPaymentStatus,
            @Param("paymentStatus") PaymentStatus paymentStatus,
            Pageable pageable
    );
}
