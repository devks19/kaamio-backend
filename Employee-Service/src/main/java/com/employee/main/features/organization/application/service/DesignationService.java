package com.employee.main.features.organization.application.service;

import com.employee.main.features.organization.api.dto.request.CreateDesignationRequest;
import com.employee.main.features.organization.api.dto.request.UpdateDesignationRequest;
import com.employee.main.features.organization.api.dto.response.DesignationResponse;
import com.employee.main.features.organization.application.port.out.OrganizationReferencePort;
import com.employee.main.features.organization.infrastructure.persistence.entity.DesignationEntity;
import com.employee.main.features.organization.infrastructure.persistence.repository.JpaDesignationRepository;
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
public class DesignationService {

    private final JpaDesignationRepository designationRepository;
    private final OrganizationReferencePort organizationReferencePort;
    private final TwoLevelCacheService cacheService;
    private final EmployeeProperties employeeProperties;

    @Transactional(readOnly = true)
    public List<DesignationResponse> listDesignations(boolean activeOnly) {
        String key = CacheConstants.DESIGNATIONS_KEY + ":" + activeOnly;
        DesignationResponse.CatalogCache cached = cacheService.getOrLoad(
                key,
                DesignationResponse.CatalogCache.class,
                employeeProperties.getCache().getCatalogTtl(),
                employeeProperties.getCache().getJitterSeconds(),
                () -> {
                    List<DesignationEntity> entities = activeOnly
                            ? designationRepository.findAllByActiveTrueOrderByGradeLevelAscTitleAsc()
                            : designationRepository.findAllByOrderByGradeLevelAscTitleAsc();
                    return new DesignationResponse.CatalogCache(entities.stream().map(DesignationResponse::from).toList());
                }
        );
        return cached != null ? cached.items() : List.of();
    }

    @Transactional(readOnly = true)
    public DesignationResponse getDesignation(UUID designationId) {
        return DesignationResponse.from(findEntity(designationId));
    }

    @Transactional
    public DesignationResponse createDesignation(CreateDesignationRequest request) {
        String normalizedCode = request.code().trim().toUpperCase(Locale.ROOT);
        String trimmedTitle = request.title().trim();

        if (designationRepository.existsByCodeIgnoreCase(normalizedCode)) {
            throw new ConflictException(ErrorCode.DESIGNATION_ALREADY_EXISTS, "Designation code already exists");
        }
        if (designationRepository.existsByTitleIgnoreCase(trimmedTitle)) {
            throw new ConflictException(ErrorCode.DESIGNATION_ALREADY_EXISTS, "Designation title already exists");
        }

        DesignationEntity entity = new DesignationEntity();
        entity.setId(UUID.randomUUID());
        entity.setCode(normalizedCode);
        entity.setTitle(trimmedTitle);
        entity.setGradeLevel(request.gradeLevel() != null ? request.gradeLevel() : 1);
        entity.setDescription(trimToNull(request.description()));
        entity.setActive(true);

        try {
            DesignationEntity saved = designationRepository.saveAndFlush(entity);
            evictCatalogCache();
            return DesignationResponse.from(saved);
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException(ErrorCode.DESIGNATION_ALREADY_EXISTS, "Designation code or title already exists");
        }
    }

    @Transactional
    public DesignationResponse updateDesignation(UUID designationId, UpdateDesignationRequest request) {
        DesignationEntity entity = findEntity(designationId);
        if (request.version() != null && !request.version().equals(entity.getVersion())) {
            throw new ConflictException(ErrorCode.DATA_CONFLICT, "Designation was modified concurrently");
        }

        String normalizedCode = request.code().trim().toUpperCase(Locale.ROOT);
        String trimmedTitle = request.title().trim();

        if (designationRepository.existsByCodeIgnoreCaseAndIdNot(normalizedCode, designationId)) {
            throw new ConflictException(ErrorCode.DESIGNATION_ALREADY_EXISTS, "Designation code already exists");
        }
        if (designationRepository.existsByTitleIgnoreCaseAndIdNot(trimmedTitle, designationId)) {
            throw new ConflictException(ErrorCode.DESIGNATION_ALREADY_EXISTS, "Designation title already exists");
        }

        entity.setCode(normalizedCode);
        entity.setTitle(trimmedTitle);
        if (request.gradeLevel() != null) {
            entity.setGradeLevel(request.gradeLevel());
        }
        entity.setDescription(trimToNull(request.description()));
        if (request.active() != null) {
            entity.setActive(request.active());
        }

        try {
            DesignationEntity saved = designationRepository.saveAndFlush(entity);
            evictCatalogCache();
            return DesignationResponse.from(saved);
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException(ErrorCode.DESIGNATION_ALREADY_EXISTS, "Designation code or title already exists");
        }
    }

    @Transactional
    public void deleteDesignation(UUID designationId) {
        DesignationEntity entity = findEntity(designationId);
        if (organizationReferencePort.isDesignationAssigned(designationId)) {
            throw new ConflictException(
                    ErrorCode.DESIGNATION_IN_USE,
                    "Designation cannot be deleted while employees are assigned to it"
            );
        }
        try {
            designationRepository.delete(entity);
            designationRepository.flush();
            evictCatalogCache();
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException(
                    ErrorCode.DESIGNATION_IN_USE,
                    "Designation cannot be deleted while employees are assigned to it"
            );
        }
    }

    private DesignationEntity findEntity(UUID designationId) {
        return designationRepository.findById(designationId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        ErrorCode.DESIGNATION_NOT_FOUND,
                        "Designation not found"
                ));
    }

    private void evictCatalogCache() {
        cacheService.evict(CacheConstants.DESIGNATIONS_KEY + ":true");
        cacheService.evict(CacheConstants.DESIGNATIONS_KEY + ":false");
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
