package com.core.main.features.order.application.service;

import com.core.main.features.catalog.application.service.PricingHistoryService;
import com.core.main.features.catalog.domain.policy.PricingCalculator;
import com.core.main.features.catalog.infrastructure.persistence.entity.ServiceOfferingEntity;
import com.core.main.features.catalog.infrastructure.persistence.repository.JpaServiceOfferingRepository;
import com.core.main.features.lifecycle.application.port.CoreOutboxPort;
import com.core.main.features.order.api.dto.request.CreateServiceRequestDto;
import com.core.main.features.order.api.dto.request.PatchServiceRequestDto;
import com.core.main.features.order.api.dto.response.ServiceRequestResponse;
import com.core.main.features.order.domain.enums.RequestStatus;
import com.core.main.features.order.infrastructure.persistence.entity.ServiceRequestEntity;
import com.core.main.features.order.infrastructure.persistence.repository.JpaServiceRequestRepository;
import com.core.main.infrastructure.client.ExternalDirectoryPort;
import com.core.main.infrastructure.security.AuthenticatedUser;
import com.core.main.infrastructure.security.SecurityAccessEvaluator;
import com.core.main.shared.constants.MessagingConstants;
import com.core.main.shared.constants.SecurityConstants;
import com.core.main.shared.exception.ConflictException;
import com.core.main.shared.exception.ErrorCode;
import com.core.main.shared.exception.ForbiddenOperationException;
import com.core.main.shared.exception.ResourceNotFoundException;
import com.core.main.shared.exception.ValidationException;
import org.slf4j.MDC;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.Map;
import java.util.UUID;

@Service
public class ServiceRequestService {

    private static final UUID PLACEHOLDER_UUID = new UUID(0L, 0L);

    private final JpaServiceRequestRepository requestRepository;
    private final JpaServiceOfferingRepository serviceRepository;
    private final PricingHistoryService pricingHistoryService;
    private final ExternalDirectoryPort externalDirectoryPort;
    private final CoreOutboxPort outboxPort;
    private final SecurityAccessEvaluator securityAccessEvaluator;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    public ServiceRequestService(
            JpaServiceRequestRepository requestRepository,
            JpaServiceOfferingRepository serviceRepository,
            PricingHistoryService pricingHistoryService,
            ExternalDirectoryPort externalDirectoryPort,
            CoreOutboxPort outboxPort,
            SecurityAccessEvaluator securityAccessEvaluator,
            TransactionTemplate transactionTemplate,
            Clock clock
    ) {
        this.requestRepository = requestRepository;
        this.serviceRepository = serviceRepository;
        this.pricingHistoryService = pricingHistoryService;
        this.externalDirectoryPort = externalDirectoryPort;
        this.outboxPort = outboxPort;
        this.securityAccessEvaluator = securityAccessEvaluator;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
        this.securityAccessEvaluator.registerRequestOwnershipResolver(requestRepository::existsByIdAndAuthUserId);
    }

    public ServiceRequestResponse createRequest(CreateServiceRequestDto dto, Authentication authentication) {
        validateTimeWindow(dto.preferredStartAt(), dto.preferredEndAt());
        validateCoordinates(dto.latitude(), dto.longitude());

        UUID actorUserId = extractActorUserId(authentication);
        boolean privileged = securityAccessEvaluator.hasPermission(authentication, SecurityConstants.PERMISSION_BOOKING_WRITE);
        ExternalDirectoryPort.CustomerSnapshot customerSnapshot =
                externalDirectoryPort.verifyCustomerAndAddress(dto.customerId(), dto.addressId());

        UUID ownerAuthUserId = actorUserId;
        if (customerSnapshot != null && customerSnapshot.authUserId() != null) {
            if (!privileged && !customerSnapshot.authUserId().equals(actorUserId)) {
                throw new ForbiddenOperationException(
                        ErrorCode.FORBIDDEN,
                        "You cannot create a service request for another customer's account"
                );
            }
            ownerAuthUserId = customerSnapshot.authUserId();
        }

        Double resolvedLat = dto.latitude() != null ? dto.latitude()
                : (customerSnapshot != null ? customerSnapshot.addressLatitude() : null);
        Double resolvedLon = dto.longitude() != null ? dto.longitude()
                : (customerSnapshot != null ? customerSnapshot.addressLongitude() : null);

        UUID finalOwnerAuthUserId = ownerAuthUserId;
        return transactionTemplate.execute(tx -> {
            ServiceOfferingEntity service = serviceRepository.findById(dto.serviceId())
                    .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.SERVICE_NOT_FOUND, "Service not found"));
            if (!service.isActive() || !service.isAvailable()) {
                throw new ConflictException(ErrorCode.BOOKING_UNAVAILABLE, "Service is not currently available");
            }

            BigDecimal qty = dto.requestedQuantity() != null
                    ? dto.requestedQuantity()
                    : BigDecimal.valueOf(service.getMinQuantity());
            PricingCalculator.PricingSnapshot pricingPreview = PricingCalculator.calculate(
                    service, qty, dto.proposedQuoteAmount()
            );

            Long seq = requestRepository.nextRequestSequence();
            String requestNumber = "REQ-%05d".formatted(seq != null ? seq : 1L);

            ServiceRequestEntity entity = new ServiceRequestEntity();
            entity.setId(UUID.randomUUID());
            entity.setRequestNumber(requestNumber);
            entity.setCustomerId(dto.customerId());
            entity.setAuthUserId(finalOwnerAuthUserId);
            entity.setAddressId(dto.addressId());
            entity.setServiceId(service.getId());
            entity.setServiceNameSnapshot(service.getName());
            entity.setStatus(RequestStatus.DRAFT);
            entity.setRequestedQuantity(pricingPreview.quantity());
            entity.setProposedQuoteAmount(dto.proposedQuoteAmount());
            entity.setCurrency(pricingPreview.currency());
            entity.setPreferredStartAt(dto.preferredStartAt());
            entity.setPreferredEndAt(dto.preferredEndAt());
            entity.setServiceLatitude(resolvedLat);
            entity.setServiceLongitude(resolvedLon);
            entity.setNotes(trimToNull(dto.notes()));

            ServiceRequestEntity saved = requestRepository.saveAndFlush(entity);
            pricingHistoryService.recordCalculation(
                    service,
                    pricingPreview,
                    dto.proposedQuoteAmount(),
                    "SERVICE_REQUEST",
                    saved.getId(),
                    saved.getCustomerId(),
                    actorUserId
            );
            outboxPort.enqueueEvent(
                    "SERVICE_REQUEST",
                    saved.getId(),
                    MessagingConstants.EVENT_SERVICE_REQUEST_CREATED,
                    MessagingConstants.ROUTING_SERVICE_REQUEST_CREATED,
                    MDC.get(SecurityConstants.MDC_TRACE_ID),
                    Map.of(
                            "requestId", saved.getId(),
                            "requestNumber", saved.getRequestNumber(),
                            "customerId", saved.getCustomerId(),
                            "serviceId", saved.getServiceId(),
                            "status", saved.getStatus().name(),
                            "occurredAt", clock.instant().toString()
                    )
            );
            return ServiceRequestResponse.from(saved);
        });
    }

    @Transactional(readOnly = true)
    public ServiceRequestResponse getRequest(UUID requestId) {
        return ServiceRequestResponse.from(requestRepository.findById(requestId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        ErrorCode.SERVICE_REQUEST_NOT_FOUND, "Service request not found"
                )));
    }

    @Transactional(readOnly = true)
    public Page<ServiceRequestResponse> listRequests(
            UUID customerId,
            RequestStatus status,
            UUID serviceId,
            Pageable pageable,
            Authentication authentication
    ) {
        boolean privileged = securityAccessEvaluator.hasPermission(authentication, SecurityConstants.PERMISSION_BOOKING_READ);
        UUID actorUserId = extractActorUserId(authentication);
        boolean filterByOwner = !privileged && actorUserId != null;

        Pageable bounded = PageRequest.of(
                Math.max(pageable.getPageNumber(), 0),
                Math.min(Math.max(pageable.getPageSize(), 1), 100),
                Sort.by(Sort.Direction.DESC, "createdAt")
        );
        return requestRepository.searchRequests(
                filterByOwner,
                actorUserId != null ? actorUserId : PLACEHOLDER_UUID,
                customerId != null,
                customerId != null ? customerId : PLACEHOLDER_UUID,
                status != null,
                status != null ? status : RequestStatus.DRAFT,
                serviceId != null,
                serviceId != null ? serviceId : PLACEHOLDER_UUID,
                bounded
        ).map(ServiceRequestResponse::from);
    }

    @Transactional
    public ServiceRequestResponse patchRequest(UUID requestId, PatchServiceRequestDto dto) {
        ServiceRequestEntity entity = requestRepository.findByIdForUpdate(requestId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.SERVICE_REQUEST_NOT_FOUND, "Service request not found"));
        if (dto.version() != null && !dto.version().equals(entity.getVersion())) {
            throw new ConflictException(ErrorCode.DATA_CONFLICT, "Service request was modified concurrently");
        }
        if (entity.getStatus() != RequestStatus.DRAFT && entity.getStatus() != RequestStatus.SUBMITTED) {
            throw new ConflictException(
                    ErrorCode.INVALID_REQUEST,
                    "Service request can only be modified in DRAFT or SUBMITTED status"
            );
        }

        if (dto.addressId() != null) entity.setAddressId(dto.addressId());
        if (dto.requestedQuantity() != null) entity.setRequestedQuantity(dto.requestedQuantity());
        if (dto.proposedQuoteAmount() != null) entity.setProposedQuoteAmount(dto.proposedQuoteAmount());
        if (dto.preferredStartAt() != null) entity.setPreferredStartAt(dto.preferredStartAt());
        if (dto.preferredEndAt() != null) entity.setPreferredEndAt(dto.preferredEndAt());
        validateTimeWindow(entity.getPreferredStartAt(), entity.getPreferredEndAt());

        if (dto.latitude() != null || dto.longitude() != null) {
            Double nextLat = dto.latitude() != null ? dto.latitude() : entity.getServiceLatitude();
            Double nextLon = dto.longitude() != null ? dto.longitude() : entity.getServiceLongitude();
            validateCoordinates(nextLat, nextLon);
            entity.setServiceLatitude(nextLat);
            entity.setServiceLongitude(nextLon);
        }
        if (dto.notes() != null) entity.setNotes(trimToNull(dto.notes()));

        ServiceOfferingEntity service = serviceRepository.findById(entity.getServiceId())
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.SERVICE_NOT_FOUND, "Service not found"));
        PricingCalculator.calculate(service, entity.getRequestedQuantity(), entity.getProposedQuoteAmount());

        return ServiceRequestResponse.from(requestRepository.saveAndFlush(entity));
    }

    @Transactional
    public ServiceRequestResponse submitRequest(UUID requestId) {
        ServiceRequestEntity entity = requestRepository.findByIdForUpdate(requestId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.SERVICE_REQUEST_NOT_FOUND, "Service request not found"));
        if (entity.getStatus() == RequestStatus.SUBMITTED) {
            return ServiceRequestResponse.from(entity);
        }
        if (entity.getStatus() != RequestStatus.DRAFT) {
            throw new ConflictException(
                    ErrorCode.ORDER_INVALID_STATE_TRANSITION,
                    "Only DRAFT service requests can be submitted"
            );
        }
        entity.setStatus(RequestStatus.SUBMITTED);
        return ServiceRequestResponse.from(requestRepository.saveAndFlush(entity));
    }

    private void validateTimeWindow(java.time.Instant start, java.time.Instant end) {
        if (start != null && end != null && !end.isAfter(start)) {
            throw new ValidationException("preferredEndAt must be after preferredStartAt");
        }
    }

    private void validateCoordinates(Double lat, Double lon) {
        if ((lat == null) != (lon == null)) {
            throw new ValidationException("Both latitude and longitude must be provided together");
        }
        if (lat != null && (lat < -90.0 || lat > 90.0 || lon < -180.0 || lon > 180.0)) {
            throw new ValidationException("Geographic coordinates out of range");
        }
    }

    private UUID extractActorUserId(Authentication authentication) {
        if (authentication != null && authentication.getPrincipal() instanceof AuthenticatedUser user) {
            return user.userId();
        }
        return null;
    }

    private String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
