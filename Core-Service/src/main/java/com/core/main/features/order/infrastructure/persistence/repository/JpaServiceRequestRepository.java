package com.core.main.features.order.infrastructure.persistence.repository;

import com.core.main.features.order.domain.enums.RequestStatus;
import com.core.main.features.order.infrastructure.persistence.entity.ServiceRequestEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface JpaServiceRequestRepository extends JpaRepository<ServiceRequestEntity, UUID> {

    boolean existsByIdAndAuthUserId(UUID requestId, UUID authUserId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM ServiceRequestEntity r WHERE r.id = :requestId")
    Optional<ServiceRequestEntity> findByIdForUpdate(@Param("requestId") UUID requestId);

    @Query(value = "SELECT nextval('service_request_seq')", nativeQuery = true)
    Long nextRequestSequence();

    @Query("""
            SELECT r FROM ServiceRequestEntity r
            WHERE (:hasAuthUser = false OR r.authUserId = :authUserId)
              AND (:hasCustomer = false OR r.customerId = :customerId)
              AND (:hasStatus = false OR r.status = :status)
              AND (:hasService = false OR r.serviceId = :serviceId)
            """)
    Page<ServiceRequestEntity> searchRequests(
            @Param("hasAuthUser") boolean hasAuthUser,
            @Param("authUserId") UUID authUserId,
            @Param("hasCustomer") boolean hasCustomer,
            @Param("customerId") UUID customerId,
            @Param("hasStatus") boolean hasStatus,
            @Param("status") RequestStatus status,
            @Param("hasService") boolean hasService,
            @Param("serviceId") UUID serviceId,
            Pageable pageable
    );
}
