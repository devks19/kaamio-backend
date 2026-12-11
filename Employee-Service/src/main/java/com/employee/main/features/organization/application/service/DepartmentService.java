package com.employee.main.features.organization.application.service;

import com.employee.main.features.organization.api.dto.request.CreateDepartmentRequest;
import com.employee.main.features.organization.api.dto.request.UpdateDepartmentRequest;
import com.employee.main.features.organization.api.dto.response.DepartmentResponse;
import com.employee.main.features.organization.application.port.out.OrganizationReferencePort;
import com.employee.main.features.organization.infrastructure.persistence.entity.DepartmentEntity;
import com.employee.main.features.organization.infrastructure.persistence.repository.JpaDepartmentRepository;
import com.employee.main.infrastructure.cache.TwoLevelCacheService;
import com.employee.main.infrastructure.config.EmployeeProperties;
import com.employee.main.shared.constants.CacheConstants;
import com.employee.main.shared.exception.ConflictException;
import com.employee.main.shared.exception.ErrorCode;
import com.employee.main.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class DepartmentService {

    private final JpaDepartmentRepository departmentRepository;
    private final OrganizationReferencePort organizationReferencePort;
    private final TwoLevelCacheService cacheService;
    private final EmployeeProperties employeeProperties;

    @Transactional(readOnly = true)
    public List<DepartmentResponse> listDepartments(boolean activeOnly) {
        String key = CacheConstants.DEPARTMENTS_KEY + ":" + activeOnly;
        DepartmentResponse.CatalogCache cached = cacheService.getOrLoad(
                key,
                DepartmentResponse.CatalogCache.class,
                employeeProperties.getCache().getCatalogTtl(),
                employeeProperties.getCache().getJitterSeconds(),
                () -> {
                    List<DepartmentEntity> entities = activeOnly
                            ? departmentRepository.findAllByActiveTrueOrderByNameAsc()
                            : departmentRepository.findAllByOrderByNameAsc();
                    return new DepartmentResponse.CatalogCache(entities.stream().map(DepartmentResponse::from).toList());
                }
        );
        return cached != null ? cached.items() : List.of();
    }

    @Transactional(readOnly = true)
    public DepartmentResponse getDepartment(UUID departmentId) {
        return DepartmentResponse.from(findEntity(departmentId));
    }

    @Transactional
    public DepartmentResponse createDepartment(CreateDepartmentRequest request) {
        String normalizedCode = request.code().trim().toUpperCase(Locale.ROOT);
        String trimmedName = request.name().trim();

        if (departmentRepository.existsByCodeIgnoreCase(normalizedCode)) {
            throw new ConflictException(ErrorCode.DEPARTMENT_ALREADY_EXISTS, "Department code already exists");
        }
        if (departmentRepository.existsByNameIgnoreCase(trimmedName)) {
            throw new ConflictException(ErrorCode.DEPARTMENT_ALREADY_EXISTS, "Department name already exists");
        }

        DepartmentEntity entity = new DepartmentEntity();
        entity.setId(UUID.randomUUID());
        entity.setCode(normalizedCode);
        entity.setName(trimmedName);
        entity.setDescription(trimToNull(request.description()));
        entity.setActive(true);

        try {
            DepartmentEntity saved = departmentRepository.saveAndFlush(entity);
            evictCatalogCache();
            return DepartmentResponse.from(saved);
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException(ErrorCode.DEPARTMENT_ALREADY_EXISTS, "Department code or name already exists");
        }
    }

    @Transactional
    public DepartmentResponse updateDepartment(UUID departmentId, UpdateDepartmentRequest request) {
        DepartmentEntity entity = findEntity(departmentId);
        if (request.version() != null && !request.version().equals(entity.getVersion())) {
            throw new ConflictException(ErrorCode.DATA_CONFLICT, "Department was modified concurrently");
        }

        String normalizedCode = request.code().trim().toUpperCase(Locale.ROOT);
        String trimmedName = request.name().trim();

        if (departmentRepository.existsByCodeIgnoreCaseAndIdNot(normalizedCode, departmentId)) {
            throw new ConflictException(ErrorCode.DEPARTMENT_ALREADY_EXISTS, "Department code already exists");
        }
        if (departmentRepository.existsByNameIgnoreCaseAndIdNot(trimmedName, departmentId)) {
            throw new ConflictException(ErrorCode.DEPARTMENT_ALREADY_EXISTS, "Department name already exists");
        }

        entity.setCode(normalizedCode);
        entity.setName(trimmedName);
        entity.setDescription(trimToNull(request.description()));
        if (request.active() != null) {
            entity.setActive(request.active());
        }

        try {
            DepartmentEntity saved = departmentRepository.saveAndFlush(entity);
            evictCatalogCache();
            return DepartmentResponse.from(saved);
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException(ErrorCode.DEPARTMENT_ALREADY_EXISTS, "Department code or name already exists");
        }
    }

    @Transactional
    public void deleteDepartment(UUID departmentId) {
        DepartmentEntity entity = findEntity(departmentId);
        if (organizationReferencePort.isDepartmentAssigned(departmentId)) {
            throw new ConflictException(
                    ErrorCode.DEPARTMENT_IN_USE,
                    "Department cannot be deleted while employees are assigned to it"
            );
        }
        try {
            departmentRepository.delete(entity);
            departmentRepository.flush();
            evictCatalogCache();
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException(
                    ErrorCode.DEPARTMENT_IN_USE,
                    "Department cannot be deleted while employees are assigned to it"
            );
        }
    }

    private DepartmentEntity findEntity(UUID departmentId) {
        return departmentRepository.findById(departmentId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        ErrorCode.DEPARTMENT_NOT_FOUND,
                        "Department not found"
                ));
    }

    private void evictCatalogCache() {
        cacheService.evict(CacheConstants.DEPARTMENTS_KEY + ":true");
        cacheService.evict(CacheConstants.DEPARTMENTS_KEY + ":false");
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
