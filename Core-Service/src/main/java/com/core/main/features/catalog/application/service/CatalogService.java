package com.core.main.features.catalog.application.service;

import com.core.main.features.catalog.api.dto.request.CreateCategoryRequest;
import com.core.main.features.catalog.api.dto.request.CreateServiceRequest;
import com.core.main.features.catalog.api.dto.request.UpdateCategoryRequest;
import com.core.main.features.catalog.api.dto.request.UpdatePricingRuleRequest;
import com.core.main.features.catalog.api.dto.request.UpdateServiceRequest;
import com.core.main.features.catalog.api.dto.request.UpdateServiceStatusRequest;
import com.core.main.features.catalog.api.dto.response.ServiceCategoryResponse;
import com.core.main.features.catalog.api.dto.response.ServiceOfferingResponse;
import com.core.main.features.catalog.api.dto.response.ServicePricingResponse;
import com.core.main.features.catalog.api.dto.response.ServiceSummaryResponse;
import com.core.main.features.catalog.domain.enums.PricingModel;
import com.core.main.features.catalog.domain.policy.PricingCalculator;
import com.core.main.features.catalog.infrastructure.persistence.entity.ServiceCategoryEntity;
import com.core.main.features.catalog.infrastructure.persistence.entity.ServiceOfferingEntity;
import com.core.main.features.catalog.infrastructure.persistence.repository.JpaServiceCategoryRepository;
import com.core.main.features.catalog.infrastructure.persistence.repository.JpaServiceOfferingRepository;
import com.core.main.features.lifecycle.application.port.CoreOutboxPort;
import com.core.main.infrastructure.cache.TwoLevelCacheService;
import com.core.main.infrastructure.config.CoreProperties;
import com.core.main.shared.constants.CacheConstants;
import com.core.main.shared.constants.MessagingConstants;
import com.core.main.shared.constants.SecurityConstants;
import com.core.main.shared.exception.ConflictException;
import com.core.main.shared.exception.ErrorCode;
import com.core.main.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.slf4j.MDC;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class CatalogService {

    private static final UUID PLACEHOLDER_UUID = new UUID(0L, 0L);
    private static final Set<String> ALLOWED_SORT_FIELDS = Set.of("name", "code", "basePrice", "createdAt");

    private final JpaServiceCategoryRepository categoryRepository;
    private final JpaServiceOfferingRepository serviceRepository;
    private final PricingHistoryService pricingHistoryService;
    private final CoreOutboxPort outboxPort;
    private final TwoLevelCacheService cacheService;
    private final CoreProperties coreProperties;
    private final Clock clock;

    @Transactional(readOnly = true)
    public List<ServiceCategoryResponse> listCategories(boolean activeOnly) {
        String key = CacheConstants.CATEGORIES_KEY + ":" + activeOnly;
        ServiceCategoryResponse.CatalogCache cached = cacheService.getOrLoad(
                key,
                ServiceCategoryResponse.CatalogCache.class,
                coreProperties.getCache().getCatalogTtl(),
                coreProperties.getCache().getJitterSeconds(),
                () -> {
                    List<ServiceCategoryEntity> entities = activeOnly
                            ? categoryRepository.findAllByActiveTrueOrderByDisplayOrderAscNameAsc()
                            : categoryRepository.findAllByOrderByDisplayOrderAscNameAsc();
                    return new ServiceCategoryResponse.CatalogCache(
                            entities.stream().map(ServiceCategoryResponse::from).toList()
                    );
                }
        );
        return cached != null ? cached.items() : List.of();
    }

    @Transactional
    public ServiceCategoryResponse createCategory(CreateCategoryRequest request) {
        String code = request.code().trim().toUpperCase(Locale.ROOT);
        String name = request.name().trim();

        if (categoryRepository.existsByCodeIgnoreCase(code) || categoryRepository.existsByNameIgnoreCase(name)) {
            throw new ConflictException(ErrorCode.CATEGORY_ALREADY_EXISTS, "Service category code or name already exists");
        }

        ServiceCategoryEntity entity = new ServiceCategoryEntity();
        entity.setId(UUID.randomUUID());
        entity.setCode(code);
        entity.setName(name);
        entity.setDescription(trimToNull(request.description()));
        entity.setDisplayOrder(request.displayOrder() != null ? request.displayOrder() : 0);
        entity.setActive(true);

        try {
            ServiceCategoryEntity saved = categoryRepository.saveAndFlush(entity);
            evictCategoryCaches();
            return ServiceCategoryResponse.from(saved);
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException(ErrorCode.CATEGORY_ALREADY_EXISTS, "Service category code or name already exists");
        }
    }

    @Transactional
    public ServiceCategoryResponse updateCategory(UUID categoryId, UpdateCategoryRequest request) {
        ServiceCategoryEntity entity = categoryRepository.findById(categoryId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.CATEGORY_NOT_FOUND, "Service category not found"));
        if (request.version() != null && !request.version().equals(entity.getVersion())) {
            throw new ConflictException(ErrorCode.DATA_CONFLICT, "Service category was modified concurrently");
        }

        String code = request.code().trim().toUpperCase(Locale.ROOT);
        String name = request.name().trim();
        if (categoryRepository.existsByCodeIgnoreCaseAndIdNot(code, categoryId)
                || categoryRepository.existsByNameIgnoreCaseAndIdNot(name, categoryId)) {
            throw new ConflictException(ErrorCode.CATEGORY_ALREADY_EXISTS, "Service category code or name already exists");
        }

        entity.setCode(code);
        entity.setName(name);
        entity.setDescription(trimToNull(request.description()));
        if (request.displayOrder() != null) {
            entity.setDisplayOrder(request.displayOrder());
        }
        if (request.active() != null) {
            entity.setActive(request.active());
        }

        ServiceCategoryEntity saved = categoryRepository.saveAndFlush(entity);
        evictCategoryCaches();
        cacheService.evictL1Prefix(CacheConstants.SERVICE_PREFIX);
        return ServiceCategoryResponse.from(saved);
    }

    @Transactional
    public ServiceOfferingResponse createService(CreateServiceRequest request) {
        ServiceCategoryEntity category = categoryRepository.findById(request.categoryId())
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.CATEGORY_NOT_FOUND, "Service category not found"));

        String code = request.code().trim().toUpperCase(Locale.ROOT);
        if (serviceRepository.existsByCodeIgnoreCase(code)) {
            throw new ConflictException(ErrorCode.SERVICE_ALREADY_EXISTS, "Service code already exists");
        }

        int minQty = request.minQuantity() != null ? request.minQuantity() : 1;
        int maxQty = request.maxQuantity() != null ? request.maxQuantity() : 100;
        BigDecimal taxRate = scale(request.taxRatePercent() != null ? request.taxRatePercent() : BigDecimal.ZERO);
        BigDecimal feeRate = scale(request.platformFeePercent() != null ? request.platformFeePercent() : BigDecimal.ZERO);

        PricingCalculator.validatePricingBounds(
                request.pricingModel(),
                scale(request.basePrice()),
                scale(request.unitPrice()),
                scale(request.minPrice()),
                scale(request.maxPrice()),
                taxRate,
                feeRate,
                minQty,
                maxQty
        );

        ServiceOfferingEntity entity = new ServiceOfferingEntity();
        entity.setId(UUID.randomUUID());
        entity.setCategory(category);
        entity.setCode(code);
        entity.setName(request.name().trim());
        entity.setDescription(trimToNull(request.description()));
        entity.setPricingModel(request.pricingModel());
        entity.setCurrency(normalizeCurrency(request.currency()));
        entity.setBasePrice(scale(request.basePrice()));
        entity.setUnitPrice(scale(request.unitPrice()));
        entity.setMinPrice(scale(request.minPrice()));
        entity.setMaxPrice(scale(request.maxPrice()));
        entity.setTaxRatePercent(taxRate);
        entity.setPlatformFeePercent(feeRate);
        entity.setPricingVersion(1);
        entity.setEstimatedDurationMinutes(request.estimatedDurationMinutes() != null ? request.estimatedDurationMinutes() : 60);
        entity.setMinQuantity(minQty);
        entity.setMaxQuantity(maxQty);
        entity.setAvailable(request.available() == null || request.available());
        entity.setActive(true);
        entity.setMetadataJson(trimToNull(request.metadataJson()));

        ServiceOfferingEntity saved = serviceRepository.saveAndFlush(entity);
        pricingHistoryService.recordPricingRuleVersion(saved, "Initial pricing configuration", null);
        enqueueCatalogEvent(saved, MessagingConstants.EVENT_SERVICE_CREATED, MessagingConstants.ROUTING_SERVICE_CREATED);
        ServiceOfferingResponse response = ServiceOfferingResponse.from(saved);
        cacheService.put(CacheConstants.SERVICE_PREFIX + saved.getId(), response,
                coreProperties.getCache().getCatalogTtl(), coreProperties.getCache().getJitterSeconds());
        return response;
    }

    @Transactional(readOnly = true)
    public Page<ServiceSummaryResponse> searchServices(
            boolean activeOnly,
            boolean availableOnly,
            UUID categoryId,
            PricingModel pricingModel,
            String search,
            Pageable pageable
    ) {
        String normalizedSearch = trimToNull(search);
        boolean hasSearch = normalizedSearch != null;
        String searchPattern = hasSearch ? "%" + normalizedSearch.toLowerCase(Locale.ROOT) + "%" : "";

        return serviceRepository.searchServiceSummaries(
                activeOnly,
                availableOnly,
                categoryId != null,
                categoryId != null ? categoryId : PLACEHOLDER_UUID,
                pricingModel != null,
                pricingModel != null ? pricingModel : PricingModel.FIXED,
                hasSearch,
                searchPattern,
                sanitizePageable(pageable)
        );
    }

    @Transactional(readOnly = true)
    public ServiceOfferingResponse getServiceById(UUID serviceId) {
        return cacheService.getOrLoad(
                CacheConstants.SERVICE_PREFIX + serviceId,
                ServiceOfferingResponse.class,
                coreProperties.getCache().getCatalogTtl(),
                coreProperties.getCache().getJitterSeconds(),
                () -> serviceRepository.findByIdWithCategory(serviceId)
                        .map(ServiceOfferingResponse::from)
                        .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.SERVICE_NOT_FOUND, "Service not found"))
        );
    }

    @Transactional(readOnly = true)
    public ServicePricingResponse getPricing(UUID serviceId) {
        return cacheService.getOrLoad(
                CacheConstants.PRICING_PREFIX + serviceId,
                ServicePricingResponse.class,
                coreProperties.getCache().getPricingTtl(),
                coreProperties.getCache().getJitterSeconds(),
                () -> serviceRepository.findById(serviceId)
                        .map(ServicePricingResponse::from)
                        .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.SERVICE_NOT_FOUND, "Service not found"))
        );
    }

    @Transactional
    public ServiceOfferingResponse updateService(UUID serviceId, UpdateServiceRequest request) {
        ServiceOfferingEntity entity = findService(serviceId);
        if (request.version() != null && !request.version().equals(entity.getVersion())) {
            throw new ConflictException(ErrorCode.DATA_CONFLICT, "Service was modified concurrently");
        }
        ServiceCategoryEntity category = categoryRepository.findById(request.categoryId())
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.CATEGORY_NOT_FOUND, "Service category not found"));

        int minQty = request.minQuantity() != null ? request.minQuantity() : entity.getMinQuantity();
        int maxQty = request.maxQuantity() != null ? request.maxQuantity() : entity.getMaxQuantity();
        PricingCalculator.validatePricingBounds(
                entity.getPricingModel(),
                entity.getBasePrice(),
                entity.getUnitPrice(),
                entity.getMinPrice(),
                entity.getMaxPrice(),
                entity.getTaxRatePercent(),
                entity.getPlatformFeePercent(),
                minQty,
                maxQty
        );

        entity.setCategory(category);
        entity.setName(request.name().trim());
        entity.setDescription(trimToNull(request.description()));
        if (request.estimatedDurationMinutes() != null) {
            entity.setEstimatedDurationMinutes(request.estimatedDurationMinutes());
        }
        entity.setMinQuantity(minQty);
        entity.setMaxQuantity(maxQty);
        if (request.available() != null) {
            entity.setAvailable(request.available());
        }
        entity.setMetadataJson(trimToNull(request.metadataJson()));

        ServiceOfferingEntity saved = serviceRepository.saveAndFlush(entity);
        evictServiceCaches(serviceId);
        enqueueCatalogEvent(saved, MessagingConstants.EVENT_SERVICE_UPDATED, MessagingConstants.ROUTING_SERVICE_UPDATED);
        return ServiceOfferingResponse.from(saved);
    }

    @Transactional
    public ServiceOfferingResponse updateServiceStatus(UUID serviceId, UpdateServiceStatusRequest request) {
        ServiceOfferingEntity entity = findService(serviceId);
        if (request.version() != null && !request.version().equals(entity.getVersion())) {
            throw new ConflictException(ErrorCode.DATA_CONFLICT, "Service was modified concurrently");
        }
        if (request.active() != null) {
            entity.setActive(request.active());
        }
        if (request.available() != null) {
            entity.setAvailable(request.available());
        }
        ServiceOfferingEntity saved = serviceRepository.saveAndFlush(entity);
        evictServiceCaches(serviceId);
        enqueueCatalogEvent(saved, MessagingConstants.EVENT_SERVICE_UPDATED, MessagingConstants.ROUTING_SERVICE_UPDATED);
        return ServiceOfferingResponse.from(saved);
    }

    @Transactional
    public ServicePricingResponse updatePricing(UUID serviceId, UpdatePricingRuleRequest request) {
        ServiceOfferingEntity entity = findService(serviceId);
        if (request.version() != null && !request.version().equals(entity.getVersion())) {
            throw new ConflictException(ErrorCode.DATA_CONFLICT, "Service pricing was modified concurrently");
        }

        int minQty = request.minQuantity() != null ? request.minQuantity() : entity.getMinQuantity();
        int maxQty = request.maxQuantity() != null ? request.maxQuantity() : entity.getMaxQuantity();

        PricingCalculator.validatePricingBounds(
                request.pricingModel(),
                scale(request.basePrice()),
                scale(request.unitPrice()),
                scale(request.minPrice()),
                scale(request.maxPrice()),
                scale(request.taxRatePercent()),
                scale(request.platformFeePercent()),
                minQty,
                maxQty
        );

        entity.setPricingModel(request.pricingModel());
        if (request.currency() != null) {
            entity.setCurrency(normalizeCurrency(request.currency()));
        }
        entity.setBasePrice(scale(request.basePrice()));
        entity.setUnitPrice(scale(request.unitPrice()));
        entity.setMinPrice(scale(request.minPrice()));
        entity.setMaxPrice(scale(request.maxPrice()));
        entity.setTaxRatePercent(scale(request.taxRatePercent()));
        entity.setPlatformFeePercent(scale(request.platformFeePercent()));
        entity.setMinQuantity(minQty);
        entity.setMaxQuantity(maxQty);
        entity.setPricingVersion(entity.getPricingVersion() + 1);

        ServiceOfferingEntity saved = serviceRepository.saveAndFlush(entity);
        pricingHistoryService.recordPricingRuleVersion(
                saved,
                request.changeReason() != null ? trimToNull(request.changeReason()) : "Pricing rule updated",
                null
        );
        evictServiceCaches(serviceId);
        enqueueCatalogEvent(saved, MessagingConstants.EVENT_SERVICE_UPDATED, MessagingConstants.ROUTING_SERVICE_UPDATED);
        return ServicePricingResponse.from(saved);
    }

    private ServiceOfferingEntity findService(UUID serviceId) {
        return serviceRepository.findByIdWithCategory(serviceId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.SERVICE_NOT_FOUND, "Service not found"));
    }

    private void enqueueCatalogEvent(ServiceOfferingEntity saved, String eventType, String routingKey) {
        outboxPort.enqueueEvent(
                "SERVICE",
                saved.getId(),
                eventType,
                routingKey,
                MDC.get(SecurityConstants.MDC_TRACE_ID),
                Map.of(
                        "serviceId", saved.getId(),
                        "code", saved.getCode(),
                        "name", saved.getName(),
                        "pricingModel", saved.getPricingModel().name(),
                        "pricingVersion", saved.getPricingVersion(),
                        "active", saved.isActive(),
                        "available", saved.isAvailable(),
                        "occurredAt", clock.instant().toString()
                )
        );
    }

    private void evictCategoryCaches() {
        cacheService.evict(CacheConstants.CATEGORIES_KEY + ":true");
        cacheService.evict(CacheConstants.CATEGORIES_KEY + ":false");
    }

    private void evictServiceCaches(UUID serviceId) {
        cacheService.evict(CacheConstants.SERVICE_PREFIX + serviceId);
        cacheService.evict(CacheConstants.PRICING_PREFIX + serviceId);
    }

    private Pageable sanitizePageable(Pageable pageable) {
        int page = Math.max(pageable.getPageNumber(), 0);
        int size = Math.min(Math.max(pageable.getPageSize(), 1), 100);
        Sort sort = Sort.unsorted();
        for (Sort.Order order : pageable.getSort()) {
            if (ALLOWED_SORT_FIELDS.contains(order.getProperty())) {
                sort = sort.and(Sort.by(order.getDirection(), order.getProperty()));
            }
        }
        if (sort.isUnsorted()) {
            sort = Sort.by(Sort.Direction.ASC, "name");
        }
        return PageRequest.of(page, size, sort);
    }

    private String normalizeCurrency(String currency) {
        if (currency == null || currency.isBlank()) {
            return "INR";
        }
        return currency.trim().toUpperCase(Locale.ROOT);
    }

    private BigDecimal scale(BigDecimal val) {
        return val.setScale(2, RoundingMode.HALF_UP);
    }

    private String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
