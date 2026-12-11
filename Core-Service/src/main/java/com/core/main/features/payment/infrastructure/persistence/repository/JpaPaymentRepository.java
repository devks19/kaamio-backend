package com.core.main.features.payment.infrastructure.persistence.repository;

import com.core.main.features.order.domain.enums.PaymentStatus;
import com.core.main.features.payment.infrastructure.persistence.entity.PaymentEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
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

public interface JpaPaymentRepository extends JpaRepository<PaymentEntity, UUID> {

    boolean existsByOrderIdAndStatusIn(UUID orderId, Collection<PaymentStatus> statuses);

    @Query("""
            SELECT CASE WHEN COUNT(p.id) > 0 THEN true ELSE false END
            FROM PaymentEntity p, OrderEntity o
            WHERE p.id = :paymentId AND p.orderId = o.id AND o.authUserId = :authUserId
            """)
    boolean isOwnedByUser(@Param("paymentId") UUID paymentId, @Param("authUserId") UUID authUserId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM PaymentEntity p WHERE p.id = :paymentId")
    Optional<PaymentEntity> findByIdForUpdate(@Param("paymentId") UUID paymentId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM PaymentEntity p WHERE UPPER(p.provider) = UPPER(:provider) AND p.providerPaymentId = :providerPaymentId")
    Optional<PaymentEntity> findByProviderAndProviderPaymentIdForUpdate(
            @Param("provider") String provider,
            @Param("providerPaymentId") String providerPaymentId
    );

    @Query(value = "SELECT nextval('payment_ref_seq')", nativeQuery = true)
    Long nextPaymentReferenceSequence();

    @Query("""
            SELECT p FROM PaymentEntity p, OrderEntity o
            WHERE p.orderId = o.id
              AND (:hasAuthUser = false OR o.authUserId = :authUserId)
              AND (:hasOrderId = false OR p.orderId = :orderId)
              AND (:hasCustomerId = false OR p.customerId = :customerId)
              AND (:hasStatus = false OR p.status = :status)
              AND (:hasProvider = false OR UPPER(p.provider) = UPPER(:provider))
            """)
    Page<PaymentEntity> searchPayments(
            @Param("hasAuthUser") boolean hasAuthUser,
            @Param("authUserId") UUID authUserId,
            @Param("hasOrderId") boolean hasOrderId,
            @Param("orderId") UUID orderId,
            @Param("hasCustomerId") boolean hasCustomerId,
            @Param("customerId") UUID customerId,
            @Param("hasStatus") boolean hasStatus,
            @Param("status") PaymentStatus status,
            @Param("hasProvider") boolean hasProvider,
            @Param("provider") String provider,
            Pageable pageable
    );

    @Query("""
            SELECT p.id FROM PaymentEntity p
            WHERE p.status = 'REQUIRES_RECONCILIATION'
              AND p.updatedAt <= :updatedBefore
            ORDER BY p.updatedAt ASC
            """)
    List<UUID> findPaymentIdsRequiringReconciliation(@Param("updatedBefore") Instant updatedBefore, Pageable pageable);
}
