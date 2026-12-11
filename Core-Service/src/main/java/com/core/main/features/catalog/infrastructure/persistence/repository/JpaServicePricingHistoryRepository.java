package com.core.main.features.catalog.infrastructure.persistence.repository;

import com.core.main.features.catalog.infrastructure.persistence.entity.ServicePricingHistoryEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface JpaServicePricingHistoryRepository extends JpaRepository<ServicePricingHistoryEntity, UUID> {

    boolean existsByServiceIdAndPricingVersion(UUID serviceId, int pricingVersion);

    Page<ServicePricingHistoryEntity> findByServiceIdOrderByPricingVersionDesc(UUID serviceId, Pageable pageable);
}
