package com.customer.main.features.lifecycle.infrastructure.persistence.repository;

import com.customer.main.features.lifecycle.infrastructure.persistence.entity.CustomerEventInboxEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface JpaCustomerEventInboxRepository extends JpaRepository<CustomerEventInboxEntity, UUID> {

    boolean existsByEventId(String eventId);
}
