package com.core.main.features.catalog.infrastructure.persistence.repository;

import com.core.main.features.catalog.infrastructure.persistence.entity.PricingCalculationEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface JpaPricingCalculationRepository extends JpaRepository<PricingCalculationEntity, UUID> {

    Page<PricingCalculationEntity> findByServiceIdOrderByCalculatedAtDesc(UUID serviceId, Pageable pageable);

    List<PricingCalculationEntity> findByReferenceTypeAndReferenceIdOrderByCalculatedAtDesc(
            String referenceType,
            UUID referenceId
    );
}
