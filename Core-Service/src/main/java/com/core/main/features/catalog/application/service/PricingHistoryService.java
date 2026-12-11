package com.core.main.features.catalog.application.service;

import com.core.main.features.catalog.api.dto.request.CalculatePricingRequest;
import com.core.main.features.catalog.api.dto.response.PricingCalculationResponse;
import com.core.main.features.catalog.api.dto.response.ServicePricingHistoryResponse;
import com.core.main.features.catalog.domain.policy.PricingCalculator;
import com.core.main.features.catalog.infrastructure.persistence.entity.PricingCalculationEntity;
import com.core.main.features.catalog.infrastructure.persistence.entity.ServiceOfferingEntity;
import com.core.main.features.catalog.infrastructure.persistence.entity.ServicePricingHistoryEntity;
import com.core.main.features.catalog.infrastructure.persistence.repository.JpaPricingCalculationRepository;
import com.core.main.features.catalog.infrastructure.persistence.repository.JpaServiceOfferingRepository;
import com.core.main.features.catalog.infrastructure.persistence.repository.JpaServicePricingHistoryRepository;
import com.core.main.infrastructure.security.AuthenticatedUser;
import com.core.main.shared.exception.ConflictException;
import com.core.main.shared.exception.ErrorCode;
import com.core.main.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class PricingHistoryService {

    private final JpaServicePricingHistoryRepository pricingHistoryRepository;
    private final JpaPricingCalculationRepository calculationRepository;
    private final JpaServiceOfferingRepository serviceRepository;
    private final Clock clock;

    @Transactional
    public void recordPricingRuleVersion(ServiceOfferingEntity service, String changeReason, UUID changedBy) {
        if (pricingHistoryRepository.existsByServiceIdAndPricingVersion(service.getId(), service.getPricingVersion())) {
            return;
        }
        Instant now = clock.instant();
        ServicePricingHistoryEntity history = new ServicePricingHistoryEntity();
        history.setId(UUID.randomUUID());
        history.setServiceId(service.getId());
        history.setPricingVersion(service.getPricingVersion());
        history.setPricingModel(service.getPricingModel());
        history.setCurrency(service.getCurrency());
        history.setBasePrice(service.getBasePrice());
        history.setUnitPrice(service.getUnitPrice());
        history.setMinPrice(service.getMinPrice());
        history.setMaxPrice(service.getMaxPrice());
        history.setTaxRatePercent(service.getTaxRatePercent());
        history.setPlatformFeePercent(service.getPlatformFeePercent());
        history.setMinQuantity(service.getMinQuantity());
        history.setMaxQuantity(service.getMaxQuantity());
        history.setChangeReason(changeReason);
        history.setChangedBy(changedBy);
        history.setEffectiveFrom(now);
        history.setCreatedAt(now);
        pricingHistoryRepository.save(history);
    }

    @Transactional
    public PricingCalculationResponse calculateAndRecordPreview(
            UUID serviceId,
            CalculatePricingRequest request,
            Authentication authentication
    ) {
        ServiceOfferingEntity service = serviceRepository.findById(serviceId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.SERVICE_NOT_FOUND, "Service not found"));
        if (!service.isActive()) {
            throw new ConflictException(ErrorCode.BOOKING_UNAVAILABLE, "Service is not active");
        }
        BigDecimal qty = request != null && request.quantity() != null
                ? request.quantity()
                : BigDecimal.valueOf(service.getMinQuantity());
        BigDecimal quote = request != null ? request.proposedQuoteAmount() : null;
        PricingCalculator.PricingSnapshot snapshot = PricingCalculator.calculate(service, qty, quote);

        return recordCalculation(
                service,
                snapshot,
                quote,
                "QUOTE_PREVIEW",
                null,
                request != null ? request.customerId() : null,
                extractActorUserId(authentication)
        );
    }

    @Transactional
    public PricingCalculationResponse recordCalculation(
            ServiceOfferingEntity service,
            PricingCalculator.PricingSnapshot snapshot,
            BigDecimal proposedQuoteAmount,
            String referenceType,
            UUID referenceId,
            UUID customerId,
            UUID calculatedBy
    ) {
        PricingCalculationEntity entry = new PricingCalculationEntity();
        entry.setId(UUID.randomUUID());
        entry.setServiceId(service.getId());
        entry.setPricingVersion(snapshot.pricingVersion());
        entry.setPricingModel(snapshot.pricingModel());
        entry.setReferenceType(referenceType);
        entry.setReferenceId(referenceId);
        entry.setCustomerId(customerId);
        entry.setCurrency(snapshot.currency());
        entry.setQuantity(snapshot.quantity());
        entry.setProposedQuoteAmount(proposedQuoteAmount);
        entry.setBasePrice(snapshot.basePrice());
        entry.setUnitPrice(snapshot.unitPrice());
        entry.setSubtotalAmount(snapshot.subtotalAmount());
        entry.setPlatformFeeAmount(snapshot.platformFeeAmount());
        entry.setTaxAmount(snapshot.taxAmount());
        entry.setTotalAmount(snapshot.totalAmount());
        entry.setCalculatedBy(calculatedBy);
        entry.setCalculatedAt(clock.instant());
        return PricingCalculationResponse.from(calculationRepository.save(entry));
    }

    @Transactional(readOnly = true)
    public Page<ServicePricingHistoryResponse> listPricingHistory(UUID serviceId, Pageable pageable) {
        if (!serviceRepository.existsById(serviceId)) {
            throw new ResourceNotFoundException(ErrorCode.SERVICE_NOT_FOUND, "Service not found");
        }
        return pricingHistoryRepository.findByServiceIdOrderByPricingVersionDesc(serviceId, bound(pageable))
                .map(ServicePricingHistoryResponse::from);
    }

    @Transactional(readOnly = true)
    public Page<PricingCalculationResponse> listCalculationHistory(UUID serviceId, Pageable pageable) {
        if (!serviceRepository.existsById(serviceId)) {
            throw new ResourceNotFoundException(ErrorCode.SERVICE_NOT_FOUND, "Service not found");
        }
        return calculationRepository.findByServiceIdOrderByCalculatedAtDesc(serviceId, bound(pageable))
                .map(PricingCalculationResponse::from);
    }

    private Pageable bound(Pageable pageable) {
        return PageRequest.of(
                Math.max(pageable.getPageNumber(), 0),
                Math.min(Math.max(pageable.getPageSize(), 1), 100)
        );
    }

    private UUID extractActorUserId(Authentication authentication) {
        if (authentication != null && authentication.getPrincipal() instanceof AuthenticatedUser user) {
            return user.userId();
        }
        return null;
    }
}
