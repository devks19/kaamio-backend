package com.customer.main.features.customer.infrastructure.persistence.repository;

import com.customer.main.features.customer.infrastructure.persistence.entity.CustomerStatusHistoryEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface JpaCustomerStatusHistoryRepository extends JpaRepository<CustomerStatusHistoryEntity, UUID> {

    Page<CustomerStatusHistoryEntity> findByCustomerIdOrderByChangedAtDesc(UUID customerId, Pageable pageable);
}
