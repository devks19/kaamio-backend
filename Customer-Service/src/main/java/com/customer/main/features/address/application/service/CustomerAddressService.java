package com.customer.main.features.address.application.service;

import com.customer.main.features.address.api.dto.request.CreateCustomerAddressRequest;
import com.customer.main.features.address.api.dto.request.PatchCustomerAddressRequest;
import com.customer.main.features.address.api.dto.request.UpdateCustomerAddressRequest;
import com.customer.main.features.address.api.dto.response.CustomerAddressResponse;
import com.customer.main.features.address.api.dto.response.NearbyAddressResponse;
import com.customer.main.features.address.domain.enums.AddressType;
import com.customer.main.features.address.domain.policy.AddressValidationPolicy;
import com.customer.main.features.address.infrastructure.persistence.entity.CustomerAddressEntity;
import com.customer.main.features.address.infrastructure.persistence.repository.JpaCustomerAddressRepository;
import com.customer.main.features.customer.application.port.out.CustomerOutboxPort;
import com.customer.main.features.customer.domain.enums.CustomerHistoryAction;
import com.customer.main.features.customer.domain.policy.CustomerPolicy;
import com.customer.main.features.customer.infrastructure.persistence.entity.CustomerEntity;
import com.customer.main.features.customer.infrastructure.persistence.entity.CustomerStatusHistoryEntity;
import com.customer.main.features.customer.infrastructure.persistence.repository.JpaCustomerRepository;
import com.customer.main.features.customer.infrastructure.persistence.repository.JpaCustomerStatusHistoryRepository;
import com.customer.main.infrastructure.cache.TwoLevelCacheService;
import com.customer.main.infrastructure.config.CustomerProperties;
import com.customer.main.shared.constants.CacheConstants;
import com.customer.main.shared.constants.MessagingConstants;
import com.customer.main.shared.constants.SecurityConstants;
import com.customer.main.shared.exception.ConflictException;
import com.customer.main.shared.exception.ErrorCode;
import com.customer.main.shared.exception.ResourceNotFoundException;
import com.customer.main.shared.exception.ValidationException;
import lombok.RequiredArgsConstructor;
import org.slf4j.MDC;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.ByteBuffer;
import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class CustomerAddressService {

    private final JpaCustomerRepository customerRepository;
    private final JpaCustomerAddressRepository addressRepository;
    private final JpaCustomerStatusHistoryRepository historyRepository;
    private final CustomerOutboxPort outboxPort;
    private final TwoLevelCacheService cacheService;
    private final CustomerProperties customerProperties;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    /**
     * Acquires a PESSIMISTIC_WRITE lock on the parent customer row so concurrent address mutations
     * and default-address promotions serialize deterministically without deadlocks.
     */
    public CustomerAddressResponse addAddress(
            UUID customerId,
            CreateCustomerAddressRequest request,
            UUID actorUserId
    ) {
        AddressValidationPolicy.validateCoordinates(request.latitude(), request.longitude());

        CustomerAddressResponse created = transactionTemplate.execute(tx -> {
            CustomerEntity customer = lockCustomer(customerId);
            boolean hasDefault = addressRepository.existsByCustomerIdAndActiveTrueAndDefaultAddressTrue(customerId);
            boolean makeDefault = Boolean.TRUE.equals(request.defaultAddress()) || !hasDefault;

            if (makeDefault && hasDefault) {
                addressRepository.clearDefaultAddressForCustomer(customerId);
            }

            CustomerAddressEntity entity = new CustomerAddressEntity();
            entity.setId(UUID.randomUUID());
            entity.setCustomerId(customerId);
            entity.setLabel(trimToNull(request.label()));
            entity.setAddressType(request.addressType());
            entity.setLine1(request.line1().trim());
            entity.setLine2(trimToNull(request.line2()));
            entity.setCity(request.city().trim());
            entity.setState(request.state().trim());
            entity.setPostalCode(request.postalCode().trim());
            entity.setCountryCode(request.countryCode().trim().toUpperCase(Locale.ROOT));
            entity.setLatitude(request.latitude());
            entity.setLongitude(request.longitude());
            entity.setDefaultAddress(makeDefault);
            entity.setActive(true);

            CustomerAddressEntity saved = addressRepository.saveAndFlush(entity);
            refreshProfileCompleted(customer);

            recordHistory(customerId, CustomerHistoryAction.ADDRESS_ADDED, null,
                    saved.getCity() + "," + saved.getCountryCode(), "Address added", actorUserId);
            emitAddressEvent(customerId, saved.getId(), "ADDED");
            return CustomerAddressResponse.from(saved);
        });

        evictCustomerCaches(customerId);
        return created;
    }

    @Transactional(readOnly = true)
    public List<CustomerAddressResponse> listAddresses(
            UUID customerId,
            boolean includeInactive,
            AddressType addressType,
            String city
    ) {
        if (!customerRepository.existsById(customerId)) {
            throw new ResourceNotFoundException(ErrorCode.CUSTOMER_NOT_FOUND, "Customer not found");
        }
        String normalizedCity = trimToNull(city);
        boolean unfilteredActiveOnly = !includeInactive && addressType == null && normalizedCity == null;

        if (unfilteredActiveOnly) {
            CustomerAddressResponse.AddressListCache cached = cacheService.getOrLoad(
                    CacheConstants.ADDRESSES_PREFIX + customerId,
                    CustomerAddressResponse.AddressListCache.class,
                    customerProperties.getCache().getAddressTtl(),
                    customerProperties.getCache().getJitterSeconds(),
                    () -> new CustomerAddressResponse.AddressListCache(
                            addressRepository.findFilteredAddresses(
                                            customerId, false, false, AddressType.HOME, false, ""
                                    ).stream()
                                    .map(CustomerAddressResponse::from)
                                    .toList()
                    )
            );
            return cached != null ? cached.items() : List.of();
        }

        return addressRepository.findFilteredAddresses(
                        customerId,
                        includeInactive,
                        addressType != null,
                        addressType != null ? addressType : AddressType.HOME,
                        normalizedCity != null,
                        normalizedCity != null ? normalizedCity.toLowerCase(Locale.ROOT) : ""
                ).stream()
                .map(CustomerAddressResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public CustomerAddressResponse getAddress(UUID customerId, UUID addressId) {
        CustomerAddressEntity entity = addressRepository.findByIdAndCustomerId(addressId, customerId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.ADDRESS_NOT_FOUND, "Customer address not found"));
        return CustomerAddressResponse.from(entity);
    }

    public CustomerAddressResponse updateAddress(
            UUID customerId,
            UUID addressId,
            UpdateCustomerAddressRequest request,
            UUID actorUserId
    ) {
        AddressValidationPolicy.validateCoordinates(request.latitude(), request.longitude());

        CustomerAddressResponse updated = transactionTemplate.execute(tx -> {
            CustomerEntity customer = lockCustomer(customerId);
            CustomerAddressEntity entity = lockAddress(customerId, addressId);
            if (request.version() != null && !request.version().equals(entity.getVersion())) {
                throw new ConflictException(ErrorCode.DATA_CONFLICT, "Customer address was modified concurrently");
            }

            boolean wasDefault = entity.isDefaultAddress();
            boolean targetActive = request.active() != null ? request.active() : entity.isActive();

            if (Boolean.TRUE.equals(request.defaultAddress()) && !targetActive) {
                throw new ConflictException(ErrorCode.ADDRESS_STATE_CONFLICT, "Inactive address cannot be set as default");
            }

            entity.setLabel(trimToNull(request.label()));
            entity.setAddressType(request.addressType());
            entity.setLine1(request.line1().trim());
            entity.setLine2(trimToNull(request.line2()));
            entity.setCity(request.city().trim());
            entity.setState(request.state().trim());
            entity.setPostalCode(request.postalCode().trim());
            entity.setCountryCode(request.countryCode().trim().toUpperCase(Locale.ROOT));
            entity.setLatitude(request.latitude());
            entity.setLongitude(request.longitude());
            entity.setActive(targetActive);

            applyDefaultTransition(customerId, entity, wasDefault, request.defaultAddress(), targetActive);

            CustomerAddressEntity saved = addressRepository.saveAndFlush(entity);
            refreshProfileCompleted(customer);

            recordHistory(customerId, CustomerHistoryAction.ADDRESS_UPDATED, null,
                    saved.getCity() + "," + saved.getCountryCode(), "Address updated", actorUserId);
            emitAddressEvent(customerId, saved.getId(), "UPDATED");
            return CustomerAddressResponse.from(saved);
        });

        evictCustomerCaches(customerId);
        return updated;
    }

    public CustomerAddressResponse patchAddress(
            UUID customerId,
            UUID addressId,
            PatchCustomerAddressRequest request,
            UUID actorUserId
    ) {
        CustomerAddressResponse updated = transactionTemplate.execute(tx -> {
            CustomerEntity customer = lockCustomer(customerId);
            CustomerAddressEntity entity = lockAddress(customerId, addressId);
            if (request.version() != null && !request.version().equals(entity.getVersion())) {
                throw new ConflictException(ErrorCode.DATA_CONFLICT, "Customer address was modified concurrently");
            }

            Double nextLat = request.latitude() != null ? request.latitude() : entity.getLatitude();
            Double nextLon = request.longitude() != null ? request.longitude() : entity.getLongitude();
            AddressValidationPolicy.validateCoordinates(nextLat, nextLon);

            if (request.label() != null) entity.setLabel(trimToNull(request.label()));
            if (request.addressType() != null) entity.setAddressType(request.addressType());
            if (request.line1() != null) {
                if (request.line1().isBlank()) throw new ValidationException("Address line 1 must not be blank");
                entity.setLine1(request.line1().trim());
            }
            if (request.line2() != null) entity.setLine2(trimToNull(request.line2()));
            if (request.city() != null) {
                if (request.city().isBlank()) throw new ValidationException("City must not be blank");
                entity.setCity(request.city().trim());
            }
            if (request.state() != null) {
                if (request.state().isBlank()) throw new ValidationException("State must not be blank");
                entity.setState(request.state().trim());
            }
            if (request.postalCode() != null) {
                if (request.postalCode().isBlank()) throw new ValidationException("Postal code must not be blank");
                entity.setPostalCode(request.postalCode().trim());
            }
            if (request.countryCode() != null) {
                entity.setCountryCode(request.countryCode().trim().toUpperCase(Locale.ROOT));
            }
            entity.setLatitude(nextLat);
            entity.setLongitude(nextLon);

            boolean wasDefault = entity.isDefaultAddress();
            boolean targetActive = request.active() != null ? request.active() : entity.isActive();
            if (Boolean.TRUE.equals(request.defaultAddress()) && !targetActive) {
                throw new ConflictException(ErrorCode.ADDRESS_STATE_CONFLICT, "Inactive address cannot be set as default");
            }
            entity.setActive(targetActive);

            applyDefaultTransition(customerId, entity, wasDefault, request.defaultAddress(), targetActive);

            CustomerAddressEntity saved = addressRepository.saveAndFlush(entity);
            refreshProfileCompleted(customer);

            recordHistory(customerId, CustomerHistoryAction.ADDRESS_UPDATED, null,
                    saved.getCity() + "," + saved.getCountryCode(), "Address patched", actorUserId);
            emitAddressEvent(customerId, saved.getId(), "UPDATED");
            return CustomerAddressResponse.from(saved);
        });

        evictCustomerCaches(customerId);
        return updated;
    }

    public CustomerAddressResponse setDefaultAddress(UUID customerId, UUID addressId, UUID actorUserId) {
        CustomerAddressResponse updated = transactionTemplate.execute(tx -> {
            lockCustomer(customerId);
            CustomerAddressEntity entity = lockAddress(customerId, addressId);
            if (!entity.isActive()) {
                throw new ConflictException(ErrorCode.ADDRESS_STATE_CONFLICT, "Inactive address cannot be set as default");
            }

            if (!entity.isDefaultAddress()) {
                addressRepository.clearDefaultAddressForCustomer(customerId);
                entity.setDefaultAddress(true);
                entity = addressRepository.saveAndFlush(entity);

                recordHistory(customerId, CustomerHistoryAction.DEFAULT_ADDRESS_CHANGED, null,
                        addressId.toString(), "Default address changed", actorUserId);
                emitAddressEvent(customerId, addressId, "DEFAULT_CHANGED");
            }
            return CustomerAddressResponse.from(entity);
        });

        evictCustomerCaches(customerId);
        return updated;
    }

    public void deleteAddress(UUID customerId, UUID addressId, UUID actorUserId) {
        transactionTemplate.executeWithoutResult(tx -> {
            CustomerEntity customer = lockCustomer(customerId);
            CustomerAddressEntity entity = lockAddress(customerId, addressId);
            boolean wasDefault = entity.isDefaultAddress();

            addressRepository.delete(entity);
            addressRepository.flush();

            if (wasDefault) {
                addressRepository.findFirstByCustomerIdAndActiveTrueAndIdNotOrderByUpdatedAtDescCreatedAtDesc(
                        customerId, addressId
                ).ifPresent(nextDefault -> {
                    nextDefault.setDefaultAddress(true);
                    addressRepository.saveAndFlush(nextDefault);
                });
            }

            refreshProfileCompleted(customer);
            recordHistory(customerId, CustomerHistoryAction.ADDRESS_DELETED,
                    addressId.toString(), null, "Customer address deleted", actorUserId);
            emitAddressEvent(customerId, addressId, "DELETED");
        });

        evictCustomerCaches(customerId);
    }

    @Transactional(readOnly = true)
    public Page<NearbyAddressResponse> findNearbyAddresses(
            double latitude,
            double longitude,
            double radiusKm,
            Pageable pageable
    ) {
        AddressValidationPolicy.BoundingBox box = AddressValidationPolicy.computeBoundingBox(latitude, longitude, radiusKm);
        Pageable bounded = PageRequest.of(
                Math.max(pageable.getPageNumber(), 0),
                Math.min(Math.max(pageable.getPageSize(), 1), 100)
        );
        return addressRepository.findNearbyActiveAddresses(
                latitude,
                longitude,
                box.minLat(),
                box.maxLat(),
                box.minLon(),
                box.maxLon(),
                radiusKm,
                bounded
        ).map(this::mapNearbyRow);
    }

    private void applyDefaultTransition(
            UUID customerId,
            CustomerAddressEntity entity,
            boolean wasDefault,
            Boolean requestedDefault,
            boolean targetActive
    ) {
        if (!targetActive) {
            entity.setDefaultAddress(false);
            if (wasDefault) {
                addressRepository.findFirstByCustomerIdAndActiveTrueAndIdNotOrderByUpdatedAtDescCreatedAtDesc(
                        customerId, entity.getId()
                ).ifPresent(nextDefault -> {
                    nextDefault.setDefaultAddress(true);
                    addressRepository.saveAndFlush(nextDefault);
                });
            }
            return;
        }

        if (Boolean.TRUE.equals(requestedDefault)) {
            addressRepository.clearDefaultAddressForCustomer(customerId);
            entity.setDefaultAddress(true);
        } else if (Boolean.FALSE.equals(requestedDefault) && wasDefault) {
            entity.setDefaultAddress(false);
            addressRepository.findFirstByCustomerIdAndActiveTrueAndIdNotOrderByUpdatedAtDescCreatedAtDesc(
                    customerId, entity.getId()
            ).ifPresent(nextDefault -> {
                nextDefault.setDefaultAddress(true);
                addressRepository.saveAndFlush(nextDefault);
            });
        }
    }

    private CustomerEntity lockCustomer(UUID customerId) {
        return customerRepository.findByIdForUpdate(customerId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.CUSTOMER_NOT_FOUND, "Customer not found"));
    }

    private CustomerAddressEntity lockAddress(UUID customerId, UUID addressId) {
        return addressRepository.findByIdAndCustomerIdForUpdate(addressId, customerId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.ADDRESS_NOT_FOUND, "Customer address not found"));
    }

    private void refreshProfileCompleted(CustomerEntity customer) {
        boolean hasActiveAddress = addressRepository.existsByCustomerIdAndActiveTrue(customer.getId());
        boolean complete = CustomerPolicy.isProfileComplete(
                customer.getFullName(),
                customer.getEmail(),
                customer.getPhoneNumber(),
                hasActiveAddress
        );
        if (customer.isProfileCompleted() != complete) {
            customer.setProfileCompleted(complete);
            customerRepository.saveAndFlush(customer);
        }
    }

    private NearbyAddressResponse mapNearbyRow(Object[] row) {
        return new NearbyAddressResponse(
                toUuid(row[0]),
                toUuid(row[1]),
                (String) row[2],
                AddressType.valueOf((String) row[3]),
                (String) row[4],
                (String) row[5],
                (String) row[6],
                (String) row[7],
                (String) row[8],
                ((Number) row[9]).doubleValue(),
                ((Number) row[10]).doubleValue(),
                Boolean.TRUE.equals(row[11]),
                ((Number) row[12]).doubleValue()
        );
    }

    private UUID toUuid(Object value) {
        if (value == null) return null;
        if (value instanceof UUID uuid) return uuid;
        if (value instanceof byte[] bytes && bytes.length == 16) {
            ByteBuffer bb = ByteBuffer.wrap(bytes);
            return new UUID(bb.getLong(), bb.getLong());
        }
        return UUID.fromString(value.toString());
    }

    private void evictCustomerCaches(UUID customerId) {
        cacheService.evict(CacheConstants.ADDRESSES_PREFIX + customerId);
        cacheService.evict(CacheConstants.SUMMARY_PREFIX + customerId);
    }

    private void recordHistory(
            UUID customerId,
            CustomerHistoryAction action,
            String previousValue,
            String newValue,
            String reason,
            UUID changedBy
    ) {
        CustomerStatusHistoryEntity history = new CustomerStatusHistoryEntity();
        history.setId(UUID.randomUUID());
        history.setCustomerId(customerId);
        history.setAction(action);
        history.setPreviousValue(previousValue);
        history.setNewValue(newValue);
        history.setReason(reason);
        history.setChangedBy(changedBy);
        history.setChangedAt(clock.instant());
        historyRepository.save(history);
    }

    private void emitAddressEvent(UUID customerId, UUID addressId, String action) {
        outboxPort.enqueueEvent(
                customerId,
                MessagingConstants.EVENT_CUSTOMER_ADDRESS_UPDATED,
                MessagingConstants.ROUTING_CUSTOMER_ADDRESS_UPDATED,
                MDC.get(SecurityConstants.MDC_TRACE_ID),
                Map.of(
                        "customerId", customerId,
                        "addressId", addressId,
                        "action", action,
                        "occurredAt", clock.instant().toString()
                )
        );
    }

    private String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
