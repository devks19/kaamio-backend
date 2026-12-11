package com.employee.main.features.lifecycle.infrastructure.persistence.repository;

import com.employee.main.features.lifecycle.infrastructure.persistence.entity.EmployeeEventInboxEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface JpaEmployeeEventInboxRepository extends JpaRepository<EmployeeEventInboxEntity, UUID> {

    boolean existsByEventId(String eventId);
}
