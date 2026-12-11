package com.employee.main.features.lifecycle.infrastructure.persistence.repository;

import com.employee.main.features.lifecycle.infrastructure.persistence.entity.OutboxEventEntity;
import com.employee.main.features.lifecycle.infrastructure.persistence.entity.OutboxStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface OutboxEventRepository extends JpaRepository<OutboxEventEntity, UUID> {

    @Query("""
            SELECT o FROM OutboxEventEntity o
            WHERE o.status = :status
              AND o.nextAttemptAt <= :now
            ORDER BY o.createdAt ASC
            """)
    List<OutboxEventEntity> findBatchForDispatch(
            @Param("status") OutboxStatus status,
            @Param("now") Instant now,
            Pageable pageable
    );
}
