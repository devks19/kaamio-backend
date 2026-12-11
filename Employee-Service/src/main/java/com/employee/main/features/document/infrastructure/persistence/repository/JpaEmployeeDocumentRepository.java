package com.employee.main.features.document.infrastructure.persistence.repository;

import com.employee.main.features.document.domain.enums.DocumentStatus;
import com.employee.main.features.document.infrastructure.persistence.entity.EmployeeDocumentEntity;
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

public interface JpaEmployeeDocumentRepository extends JpaRepository<EmployeeDocumentEntity, UUID> {

    List<EmployeeDocumentEntity> findByEmployeeIdAndStatusInOrderByCreatedAtDesc(
            UUID employeeId,
            Collection<DocumentStatus> statuses
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT d FROM EmployeeDocumentEntity d WHERE d.id = :documentId AND d.employeeId = :employeeId")
    Optional<EmployeeDocumentEntity> findByIdAndEmployeeIdForUpdate(
            @Param("documentId") UUID documentId,
            @Param("employeeId") UUID employeeId
    );

    Optional<EmployeeDocumentEntity> findByIdAndEmployeeId(UUID documentId, UUID employeeId);

    @Query("""
            SELECT d FROM EmployeeDocumentEntity d
            WHERE d.status = :status
              AND d.uploadExpiresAt IS NOT NULL
              AND d.uploadExpiresAt < :cutoff
            ORDER BY d.uploadExpiresAt ASC
            """)
    List<EmployeeDocumentEntity> findExpiredPendingUploads(
            @Param("status") DocumentStatus status,
            @Param("cutoff") Instant cutoff,
            Pageable pageable
    );
}
