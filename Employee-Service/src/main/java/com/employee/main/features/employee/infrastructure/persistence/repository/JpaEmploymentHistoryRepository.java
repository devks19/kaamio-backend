package com.employee.main.features.employee.infrastructure.persistence.repository;

import com.employee.main.features.employee.infrastructure.persistence.entity.EmploymentHistoryEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface JpaEmploymentHistoryRepository extends JpaRepository<EmploymentHistoryEntity, UUID> {

    Page<EmploymentHistoryEntity> findByEmployeeIdOrderByChangedAtDesc(UUID employeeId, Pageable pageable);
}
