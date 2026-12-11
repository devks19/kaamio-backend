package com.core.main.features.assignment.application.service;

import com.core.main.features.assignment.api.dto.request.UpsertProviderAvailabilityRequest;
import com.core.main.features.assignment.api.dto.response.ProviderAvailabilityResponse;
import com.core.main.features.assignment.api.dto.response.ProviderDiscoveryResponse;
import com.core.main.features.assignment.domain.enums.AssignmentStatus;
import com.core.main.features.assignment.domain.enums.ProviderSourceType;
import com.core.main.features.assignment.domain.policy.ProviderScoringPolicy;
import com.core.main.features.assignment.infrastructure.persistence.entity.ProviderAvailabilityEntity;
import com.core.main.features.assignment.infrastructure.persistence.entity.ProviderServiceCapabilityEntity;
import com.core.main.features.assignment.infrastructure.persistence.repository.JpaProviderAssignmentRepository;
import com.core.main.features.assignment.infrastructure.persistence.repository.JpaProviderAvailabilityRepository;
import com.core.main.features.assignment.infrastructure.persistence.repository.JpaProviderCapabilityRepository;
import com.core.main.features.order.application.port.OrderProviderReleasePort;
import com.core.main.infrastructure.cache.TwoLevelCacheService;
import com.core.main.infrastructure.client.ExternalDirectoryPort;
import com.core.main.shared.constants.CacheConstants;
import com.core.main.shared.exception.ConflictException;
import com.core.main.shared.exception.ErrorCode;
import com.core.main.shared.exception.ResourceNotFoundException;
import com.core.main.shared.exception.ValidationException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ProviderRegistryService implements OrderProviderReleasePort {

    private static final Set<AssignmentStatus> ACTIVE_ASSIGNMENT_STATUSES = Set.of(
            AssignmentStatus.ASSIGNED,
            AssignmentStatus.ACCEPTED,
            AssignmentStatus.IN_PROGRESS
    );

    private final JpaProviderAvailabilityRepository availabilityRepository;
    private final JpaProviderCapabilityRepository capabilityRepository;
    private final JpaProviderAssignmentRepository assignmentRepository;
    private final ExternalDirectoryPort externalDirectoryPort;
    private final TwoLevelCacheService cacheService;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    /**
     * Verifies EMPLOYEE providers against Employee Service BEFORE acquiring DB locks.
     */
    public ProviderAvailabilityResponse upsertProviderAvailability(
            UUID providerId,
            UpsertProviderAvailabilityRequest request
    ) {
        if ((request.latitude() == null) != (request.longitude() == null)) {
            throw new ValidationException("Both latitude and longitude must be provided together");
        }
        if (request.latitude() != null
                && (request.latitude() < -90.0 || request.latitude() > 90.0
                || request.longitude() < -180.0 || request.longitude() > 180.0)) {
            throw new ValidationException("Geographic coordinates out of range");
        }

        ExternalDirectoryPort.ProviderEmployeeSnapshot employeeSnapshot =
                request.sourceType() == ProviderSourceType.EMPLOYEE
                        ? externalDirectoryPort.verifyEmployeeProvider(providerId)
                        : null;

        boolean employeeEligible = employeeSnapshot == null
                || ("ACTIVE".equalsIgnoreCase(employeeSnapshot.employmentStatus())
                && "ACTIVE".equalsIgnoreCase(employeeSnapshot.accountStatus()));
        if (!employeeEligible) {
            throw new ConflictException(
                    ErrorCode.PROVIDER_UNAVAILABLE,
                    "Employee is not active in Employee Service and cannot be registered as an active provider"
            );
        }

        ProviderAvailabilityResponse response = transactionTemplate.execute(tx -> {
            ProviderAvailabilityEntity entity = availabilityRepository.findByProviderIdForUpdate(providerId)
                    .orElseGet(() -> {
                        ProviderAvailabilityEntity fresh = new ProviderAvailabilityEntity();
                        fresh.setId(UUID.randomUUID());
                        fresh.setProviderId(providerId);
                        return fresh;
                    });

            int nextMax = request.maxConcurrentOrders() != null ? request.maxConcurrentOrders() : entity.getMaxConcurrentOrders();
            if (nextMax < entity.getActiveAssignmentCount()) {
                throw new ConflictException(
                        ErrorCode.PROVIDER_UNAVAILABLE,
                        "maxConcurrentOrders cannot be lower than current active assignments"
                );
            }

            entity.setSourceType(request.sourceType());
            entity.setProviderCode(employeeSnapshot != null && employeeSnapshot.employeeCode() != null
                    ? employeeSnapshot.employeeCode() : request.providerCode());
            entity.setDisplayName(employeeSnapshot != null && employeeSnapshot.fullName() != null
                    ? employeeSnapshot.fullName() : request.displayName().trim());
            entity.setAccountActive(true);
            if (request.available() != null) entity.setAvailable(request.available());
            entity.setLatitude(request.latitude());
            entity.setLongitude(request.longitude());
            if (request.serviceRadiusKm() != null) entity.setServiceRadiusKm(request.serviceRadiusKm());
            entity.setMaxConcurrentOrders(nextMax);
            if (request.rating() != null) entity.setRating(request.rating());
            entity.setLastSyncedAt(clock.instant());

            ProviderAvailabilityEntity saved = availabilityRepository.saveAndFlush(entity);

            Set<UUID> serviceIds = new HashSet<>();
            if (request.capableServiceIds() != null) {
                capabilityRepository.deleteByIdProviderId(providerId);
                capabilityRepository.flush();
                List<ProviderServiceCapabilityEntity> caps = request.capableServiceIds().stream()
                        .map(sid -> new ProviderServiceCapabilityEntity(
                                new ProviderServiceCapabilityEntity.CapabilityId(providerId, sid)
                        ))
                        .toList();
                capabilityRepository.saveAll(caps);
                serviceIds.addAll(request.capableServiceIds());
            } else {
                capabilityRepository.findByIdProviderId(providerId)
                        .forEach(c -> serviceIds.add(c.getId().getServiceId()));
            }
            return ProviderAvailabilityResponse.from(saved, Set.copyOf(serviceIds));
        });

        cacheService.evict(CacheConstants.PROVIDER_PREFIX + providerId);
        return response;
    }

    @Transactional(readOnly = true)
    public ProviderAvailabilityResponse getProviderAvailability(UUID providerId) {
        ProviderAvailabilityEntity entity = availabilityRepository.findByProviderId(providerId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.PROVIDER_NOT_FOUND, "Provider not found"));
        Set<UUID> serviceIds = new HashSet<>();
        capabilityRepository.findByIdProviderId(providerId).forEach(c -> serviceIds.add(c.getId().getServiceId()));
        return ProviderAvailabilityResponse.from(entity, Set.copyOf(serviceIds));
    }

    @Transactional(readOnly = true)
    public List<ProviderDiscoveryResponse> discoverProviders(
            UUID serviceId,
            Double latitude,
            Double longitude,
            Double maxRadiusKm,
            Instant scheduledStartAt,
            Instant scheduledEndAt,
            int limit
    ) {
        if ((latitude == null) != (longitude == null)) {
            throw new ValidationException("Both latitude and longitude must be provided together");
        }
        if (latitude != null && (latitude < -90.0 || latitude > 90.0 || longitude < -180.0 || longitude > 180.0)) {
            throw new ValidationException("Geographic coordinates out of range");
        }
        Instant now = clock.instant();
        Instant windowStart = scheduledStartAt != null ? scheduledStartAt : now;
        Instant windowEnd = scheduledEndAt != null ? scheduledEndAt : windowStart.plus(1, ChronoUnit.HOURS);
        if (!windowEnd.isAfter(windowStart)) {
            throw new ValidationException("scheduledEndAt must be strictly after scheduledStartAt");
        }

        double effectiveRadius = maxRadiusKm != null ? Math.min(Math.max(maxRadiusKm, 1.0), 250.0) : 100.0;
        int boundedLimit = Math.min(Math.max(limit, 1), 50);
        boolean hasCoords = latitude != null && longitude != null;
        double lat = hasCoords ? latitude : 0.0;
        double lon = hasCoords ? longitude : 0.0;
        Double[] box = ProviderScoringPolicy.computeBoundingBox(
                hasCoords ? lat : null, hasCoords ? lon : null, effectiveRadius
        );

        List<Object[]> rawCandidates = availabilityRepository.findEligibleCandidatesRaw(
                serviceId,
                hasCoords,
                lat,
                lon,
                box[0], box[1], box[2], box[3],
                windowStart,
                windowEnd,
                PageRequest.of(0, boundedLimit)
        );
        if (rawCandidates.isEmpty()) {
            return List.of();
        }

        List<ProviderScoringPolicy.CandidateInput> inputs = new ArrayList<>(rawCandidates.size());
        for (Object[] row : rawCandidates) {
            Double distKm = row[1] != null ? ((Number) row[1]).doubleValue() : null;
            if (hasCoords && distKm != null && distKm > effectiveRadius) {
                continue;
            }
            inputs.add(new ProviderScoringPolicy.CandidateInput(
                    toUuid(row[0]),
                    distKm,
                    ((Number) row[2]).doubleValue(),
                    ((Number) row[3]).intValue(),
                    ((Number) row[4]).intValue(),
                    ((Number) row[5]).doubleValue()
            ));
        }
        if (inputs.isEmpty()) {
            return List.of();
        }

        List<ProviderScoringPolicy.RankedProvider> ranked = ProviderScoringPolicy.rankCandidates(inputs);
        List<UUID> rankedIds = ranked.stream().map(ProviderScoringPolicy.RankedProvider::providerId).toList();
        Map<UUID, ProviderAvailabilityEntity> byId = new HashMap<>();
        availabilityRepository.findAllByProviderIdIn(rankedIds).forEach(p -> byId.put(p.getProviderId(), p));

        List<ProviderDiscoveryResponse> results = new ArrayList<>(ranked.size());
        for (ProviderScoringPolicy.RankedProvider rp : ranked) {
            ProviderAvailabilityEntity p = byId.get(rp.providerId());
            if (p != null) {
                results.add(new ProviderDiscoveryResponse(
                        p.getProviderId(),
                        p.getProviderCode(),
                        p.getDisplayName(),
                        p.getSourceType(),
                        rp.distanceKm(),
                        p.getServiceRadiusKm(),
                        p.getActiveAssignmentCount(),
                        p.getMaxConcurrentOrders(),
                        p.getRating(),
                        rp.score()
                ));
            }
        }
        return results;
    }

    private UUID toUuid(Object value) {
        if (value instanceof UUID u) return u;
        if (value instanceof String s) return UUID.fromString(s);
        if (value instanceof byte[] b) {
            ByteBuffer bb = ByteBuffer.wrap(b);
            return new UUID(bb.getLong(), bb.getLong());
        }
        throw new IllegalStateException("Unsupported UUID column type: " + value);
    }

    @Override
    @Transactional
    public void releaseActiveAssignmentForOrder(UUID orderId, String finalAssignmentStatus) {
        assignmentRepository.findActiveByOrderIdForUpdate(orderId, ACTIVE_ASSIGNMENT_STATUSES)
                .ifPresent(assignment -> {
                    AssignmentStatus targetStatus = parseReleaseStatus(finalAssignmentStatus);
                    assignment.setStatus(targetStatus);
                    assignmentRepository.saveAndFlush(assignment);

                    availabilityRepository.findByProviderIdForUpdate(assignment.getProviderId())
                            .ifPresent(provider -> {
                                if (provider.getActiveAssignmentCount() > 0) {
                                    provider.setActiveAssignmentCount(provider.getActiveAssignmentCount() - 1);
                                    availabilityRepository.saveAndFlush(provider);
                                }
                            });
                });
    }

    private AssignmentStatus parseReleaseStatus(String raw) {
        if (raw == null) return AssignmentStatus.CANCELLED;
        try {
            return AssignmentStatus.valueOf(raw);
        } catch (IllegalArgumentException ex) {
            return AssignmentStatus.CANCELLED;
        }
    }
}
