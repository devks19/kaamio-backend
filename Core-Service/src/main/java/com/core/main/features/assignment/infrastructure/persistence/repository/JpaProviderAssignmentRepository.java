package com.core.main.features.assignment.infrastructure.persistence.repository;

import com.core.main.features.assignment.domain.enums.AssignmentStatus;
import com.core.main.features.assignment.infrastructure.persistence.entity.ProviderAssignmentEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface JpaProviderAssignmentRepository extends JpaRepository<ProviderAssignmentEntity, UUID> {

    List<ProviderAssignmentEntity> findByOrderIdOrderByCreatedAtDesc(UUID orderId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM ProviderAssignmentEntity a WHERE a.orderId = :orderId AND a.status IN :statuses")
    Optional<ProviderAssignmentEntity> findActiveByOrderIdForUpdate(
            @Param("orderId") UUID orderId,
            @Param("statuses") Collection<AssignmentStatus> statuses
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM ProviderAssignmentEntity a WHERE a.id = :assignmentId AND a.orderId = :orderId")
    Optional<ProviderAssignmentEntity> findByIdAndOrderIdForUpdate(
            @Param("assignmentId") UUID assignmentId,
            @Param("orderId") UUID orderId
    );

    @Query("""
            SELECT CASE WHEN COUNT(a.id) > 0 THEN true ELSE false END
            FROM ProviderAssignmentEntity a
            WHERE a.providerId = :providerId
              AND a.status IN ('ASSIGNED', 'ACCEPTED', 'IN_PROGRESS')
              AND a.scheduledStartAt < :windowEnd
              AND a.scheduledEndAt > :windowStart
            """)
    boolean hasOverlappingSlot(
            @Param("providerId") UUID providerId,
            @Param("windowStart") Instant windowStart,
            @Param("windowEnd") Instant windowEnd
    );
}
