package com.core.main.features.catalog.infrastructure.persistence.repository;

import com.core.main.features.catalog.infrastructure.persistence.entity.ServiceCategoryEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface JpaServiceCategoryRepository extends JpaRepository<ServiceCategoryEntity, UUID> {

    boolean existsByCodeIgnoreCase(String code);

    boolean existsByNameIgnoreCase(String name);

    boolean existsByCodeIgnoreCaseAndIdNot(String code, UUID id);

    boolean existsByNameIgnoreCaseAndIdNot(String name, UUID id);

    List<ServiceCategoryEntity> findAllByActiveTrueOrderByDisplayOrderAscNameAsc();

    List<ServiceCategoryEntity> findAllByOrderByDisplayOrderAscNameAsc();
}
