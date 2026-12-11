package com.core.main.features.catalog.infrastructure.persistence.repository;

import com.core.main.features.catalog.api.dto.response.ServiceSummaryResponse;
import com.core.main.features.catalog.domain.enums.PricingModel;
import com.core.main.features.catalog.infrastructure.persistence.entity.ServiceOfferingEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface JpaServiceOfferingRepository extends JpaRepository<ServiceOfferingEntity, UUID> {

    boolean existsByCodeIgnoreCase(String code);

    boolean existsByCodeIgnoreCaseAndIdNot(String code, UUID id);

    @Query("SELECT s FROM ServiceOfferingEntity s JOIN FETCH s.category WHERE s.id = :serviceId")
    Optional<ServiceOfferingEntity> findByIdWithCategory(@Param("serviceId") UUID serviceId);

    @Query(
            value = """
                    SELECT new com.core.main.features.catalog.api.dto.response.ServiceSummaryResponse(
                        s.id, c.id, c.name, s.code, s.name,
                        s.pricingModel, s.currency, s.basePrice, s.unitPrice,
                        s.minPrice, s.maxPrice, s.pricingVersion,
                        s.estimatedDurationMinutes, s.available, s.active
                    )
                    FROM ServiceOfferingEntity s
                    JOIN s.category c
                    WHERE (:activeOnly = false OR s.active = true)
                      AND (:availableOnly = false OR s.available = true)
                      AND (:hasCategory = false OR c.id = :categoryId)
                      AND (:hasPricingModel = false OR s.pricingModel = :pricingModel)
                      AND (:hasSearch = false
                           OR LOWER(s.name) LIKE :searchPattern
                           OR LOWER(s.code) LIKE :searchPattern
                           OR LOWER(COALESCE(s.description, '')) LIKE :searchPattern)
                    """,
            countQuery = """
                    SELECT COUNT(s.id)
                    FROM ServiceOfferingEntity s
                    JOIN s.category c
                    WHERE (:activeOnly = false OR s.active = true)
                      AND (:availableOnly = false OR s.available = true)
                      AND (:hasCategory = false OR c.id = :categoryId)
                      AND (:hasPricingModel = false OR s.pricingModel = :pricingModel)
                      AND (:hasSearch = false
                           OR LOWER(s.name) LIKE :searchPattern
                           OR LOWER(s.code) LIKE :searchPattern
                           OR LOWER(COALESCE(s.description, '')) LIKE :searchPattern)
                    """
    )
    Page<ServiceSummaryResponse> searchServiceSummaries(
            @Param("activeOnly") boolean activeOnly,
            @Param("availableOnly") boolean availableOnly,
            @Param("hasCategory") boolean hasCategory,
            @Param("categoryId") UUID categoryId,
            @Param("hasPricingModel") boolean hasPricingModel,
            @Param("pricingModel") PricingModel pricingModel,
            @Param("hasSearch") boolean hasSearch,
            @Param("searchPattern") String searchPattern,
            Pageable pageable
    );
}
