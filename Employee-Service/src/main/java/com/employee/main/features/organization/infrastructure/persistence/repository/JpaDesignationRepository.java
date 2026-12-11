package com.employee.main.features.organization.infrastructure.persistence.repository;

import com.employee.main.features.organization.infrastructure.persistence.entity.DesignationEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface JpaDesignationRepository extends JpaRepository<DesignationEntity, UUID> {

    boolean existsByCodeIgnoreCase(String code);

    boolean existsByTitleIgnoreCase(String title);

    boolean existsByCodeIgnoreCaseAndIdNot(String code, UUID id);

    boolean existsByTitleIgnoreCaseAndIdNot(String title, UUID id);

    List<DesignationEntity> findAllByActiveTrueOrderByGradeLevelAscTitleAsc();

    List<DesignationEntity> findAllByOrderByGradeLevelAscTitleAsc();
}
