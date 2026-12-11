package com.employee.main.features.organization.infrastructure.persistence.repository;

import com.employee.main.features.organization.infrastructure.persistence.entity.DepartmentEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface JpaDepartmentRepository extends JpaRepository<DepartmentEntity, UUID> {

    boolean existsByCodeIgnoreCase(String code);

    boolean existsByNameIgnoreCase(String name);

    boolean existsByCodeIgnoreCaseAndIdNot(String code, UUID id);

    boolean existsByNameIgnoreCaseAndIdNot(String name, UUID id);

    List<DepartmentEntity> findAllByActiveTrueOrderByNameAsc();

    List<DepartmentEntity> findAllByOrderByNameAsc();
}
