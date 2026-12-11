package com.customer.main.features.customer.application.service;

import com.customer.main.features.address.infrastructure.persistence.repository.JpaCustomerAddressRepository;
import com.customer.main.features.customer.api.dto.request.CreateCustomerRequest;
import com.customer.main.features.customer.api.dto.request.LinkCustomerAccountRequest;
import com.customer.main.features.customer.api.dto.request.PatchCustomerRequest;
import com.customer.main.features.customer.api.dto.request.UpdateCustomerRequest;
import com.customer.main.features.customer.api.dto.request.UpdateCustomerStatusRequest;
import com.customer.main.features.customer.api.dto.response.CustomerResponse;
import com.customer.main.features.customer.api.dto.response.CustomerStatusHistoryResponse;
import com.customer.main.features.customer.api.dto.response.CustomerSummaryResponse;
import com.customer.main.features.customer.application.port.out.AuthAccountPort;
import com.customer.main.features.customer.application.port.out.CustomerOutboxPort;
import com.customer.main.features.customer.application.port.out.UserProfilePort;
import com.customer.main.features.customer.domain.enums.AccountLifecycleState;
import com.customer.main.features.customer.domain.enums.CustomerHistoryAction;
import com.customer.main.features.customer.domain.enums.CustomerStatus;
import com.customer.main.features.customer.domain.enums.CustomerType;
import com.customer.main.features.customer.domain.policy.CustomerPolicy;
import com.customer.main.features.customer.infrastructure.persistence.entity.CustomerEntity;
import com.customer.main.features.customer.infrastructure.persistence.entity.CustomerStatusHistoryEntity;
import com.customer.main.features.customer.infrastructure.persistence.repository.JpaCustomerRepository;
import com.customer.main.features.customer.infrastructure.persistence.repository.JpaCustomerStatusHistoryRepository;
import com.customer.main.infrastructure.cache.TwoLevelCacheService;
import com.customer.main.infrastructure.config.CustomerProperties;
import com.customer.main.infrastructure.security.AuthenticatedUser;
import com.customer.main.infrastructure.security.SecurityAccessEvaluator;
import com.customer.main.shared.constants.CacheConstants;
import com.customer.main.shared.constants.MessagingConstants;
import com.customer.main.shared.constants.SecurityConstants;
import com.customer.main.shared.exception.ConflictException;
import com.customer.main.shared.exception.ErrorCode;
import com.customer.main.shared.exception.ForbiddenOperationException;
import com.customer.main.shared.exception.ResourceNotFoundException;
import com.customer.main.shared.exception.ValidationException;
import org.slf4j.MDC;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class CustomerService {

    private static final Set<String> ALLOWED_SORT_FIELDS = Set.of(
            "createdAt", "fullName", "customerCode", "email", "status"
    );

    private final JpaCustomerRepository customerRepository;
    private final JpaCustomerAddressRepository addressRepository;
    private final JpaCustomerStatusHistoryRepository historyRepository;
    private final CustomerCodeGenerator codeGenerator;
    private final AuthAccountPort authAccountPort;
    private final UserProfilePort userProfilePort;
    private final CustomerOutboxPort outboxPort;
    private final TwoLevelCacheService cacheService;
    private final CustomerProperties customerProperties;
    private final SecurityAccessEvaluator securityAccessEvaluator;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    public CustomerService(
            JpaCustomerRepository customerRepository,
            JpaCustomerAddressRepository addressRepository,
            JpaCustomerStatusHistoryRepository historyRepository,
            CustomerCodeGenerator codeGenerator,
            AuthAccountPort authAccountPort,
            UserProfilePort userProfilePort,
            CustomerOutboxPort outboxPort,
            TwoLevelCacheService cacheService,
            CustomerProperties customerProperties,
            SecurityAccessEvaluator securityAccessEvaluator,
            TransactionTemplate transactionTemplate,
            Clock clock
    ) {
        this.customerRepository = customerRepository;
        this.addressRepository = addressRepository;
        this.historyRepository = historyRepository;
        this.codeGenerator = codeGenerator;
        this.authAccountPort = authAccountPort;
        this.userProfilePort = userProfilePort;
        this.outboxPort = outboxPort;
        this.cacheService = cacheService;
        this.customerProperties = customerProperties;
        this.securityAccessEvaluator = securityAccessEvaluator;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
        this.securityAccessEvaluator.registerOwnershipResolver(customerRepository::existsByIdAndAuthUserId);
    }

    /**
     * Verifies optional linked Auth/User accounts BEFORE beginning the DB transaction
     * so DB connections and locks are never held during network calls.
     */
    public CustomerResponse createCustomer(CreateCustomerRequest request, Authentication authentication) {
        boolean privileged = securityAccessEvaluator.hasPermission(authentication, SecurityConstants.PERMISSION_CUSTOMER_WRITE);
        UUID actorUserId = extractActorUserId(authentication);

        UUID resolvedAuthUserId;
        if (privileged) {
            if (request.customerType() == CustomerType.GUEST && request.authUserId() != null) {
                throw new ValidationException("Guest customers cannot be created with an authUserId");
            }
            resolvedAuthUserId = request.authUserId();
        } else {
            resolvedAuthUserId = actorUserId;
        }

        AuthAccountPort.AuthAccountSnapshot authSnapshot = resolvedAuthUserId != null
                ? authAccountPort.findAccount(resolvedAuthUserId)
                : null;
        UserProfilePort.UserProfileSnapshot profileSnapshot = resolvedAuthUserId != null
                ? userProfilePort.findProfile(resolvedAuthUserId)
                : null;

        AccountLifecycleState initialAccountStatus = resolveAccountStatus(resolvedAuthUserId, authSnapshot);
        UUID resolvedProfileId = profileSnapshot != null ? profileSnapshot.userId() : null;

        CustomerResponse created = transactionTemplate.execute(tx -> {
            String normalizedEmail = normalizeEmail(request.email());
            if (normalizedEmail != null && customerRepository.existsByEmailIgnoreCase(normalizedEmail)) {
                throw new ConflictException(
                        ErrorCode.CUSTOMER_ALREADY_EXISTS,
                        "A customer record with this email already exists"
                );
            }

            UUID customerId = UUID.randomUUID();
            boolean primaryForAccount = false;
            if (resolvedAuthUserId != null) {
                boolean requestedPrimary = Boolean.TRUE.equals(request.primaryForAccount());
                boolean hasExistingPrimary = customerRepository.existsByAuthUserIdAndPrimaryForAccountTrueAndIdNot(
                        resolvedAuthUserId, customerId
                );
                primaryForAccount = requestedPrimary || !hasExistingPrimary;
                if (primaryForAccount) {
                    customerRepository.clearPrimaryForAccountExcept(resolvedAuthUserId, customerId);
                }
            }

            CustomerStatus initialStatus = request.status() != null && privileged
                    ? request.status()
                    : CustomerStatus.ACTIVE;

            String trimmedName = request.fullName().trim();
            String normalizedPhone = normalizePhone(request.phoneNumber());

            CustomerEntity entity = new CustomerEntity();
            entity.setId(customerId);
            entity.setAuthUserId(resolvedAuthUserId);
            entity.setUserProfileId(resolvedProfileId);
            entity.setCustomerCode(codeGenerator.nextCode());
            entity.setCustomerType(request.customerType());
            entity.setFullName(trimmedName);
            entity.setCompanyName(trimToNull(request.companyName()));
            entity.setEmail(normalizedEmail);
            entity.setPhoneNumber(normalizedPhone);
            entity.setStatus(initialStatus);
            entity.setAccountStatus(initialAccountStatus);
            entity.setProfileCompleted(CustomerPolicy.isProfileComplete(trimmedName, normalizedEmail, normalizedPhone, false));
            entity.setPreferredLanguage(normalizeLanguage(request.preferredLanguage()));
            entity.setMarketingOptIn(Boolean.TRUE.equals(request.marketingOptIn()));
            entity.setPrimaryForAccount(primaryForAccount);
            entity.setNotes(trimToNull(request.notes()));

            CustomerEntity saved = persistUniqueEmailSafe(entity);
            recordHistory(
                    saved.getId(),
                    CustomerHistoryAction.CREATED,
                    null,
                    saved.getCustomerCode() + ":" + saved.getStatus().name(),
                    "Customer record created",
                    actorUserId
            );
            enqueueCustomerEvent(saved, MessagingConstants.EVENT_CUSTOMER_CREATED, MessagingConstants.ROUTING_CUSTOMER_CREATED);
            return CustomerResponse.from(saved);
        });

        if (created != null) {
            evictSummaryCache(created.customerId());
        }
        return created;
    }

    @Transactional(readOnly = true)
    public CustomerResponse getCustomerById(UUID customerId) {
        return CustomerResponse.from(findEntity(customerId));
    }

    @Transactional(readOnly = true)
    public CustomerResponse getCustomerByCode(String customerCode) {
        CustomerEntity entity = customerRepository.findByCustomerCodeIgnoreCase(customerCode.trim())
                .orElseThrow(() -> new ResourceNotFoundException(
                        ErrorCode.CUSTOMER_NOT_FOUND,
                        "Customer not found for code: " + customerCode
                ));
        return CustomerResponse.from(entity);
    }

    @Transactional(readOnly = true)
    public CustomerResponse getMyCustomer(UUID authUserId, UUID selectedCustomerId) {
        return CustomerResponse.from(resolveCustomerEntityForOwner(authUserId, selectedCustomerId));
    }

    @Transactional(readOnly = true)
    public List<CustomerResponse> listMyCustomerProfiles(UUID authUserId) {
        return customerRepository.findByAuthUserIdOrderByPrimaryForAccountDescCreatedAtAsc(authUserId)
                .stream()
                .map(CustomerResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public CustomerEntity resolveCustomerEntityForOwner(UUID authUserId, UUID selectedCustomerId) {
        if (selectedCustomerId != null) {
            CustomerEntity customer = findEntity(selectedCustomerId);
            if (customer.getAuthUserId() == null || !customer.getAuthUserId().equals(authUserId)) {
                throw new ForbiddenOperationException(
                        ErrorCode.FORBIDDEN,
                        "You do not own the requested customer profile"
                );
            }
            return customer;
        }
        List<CustomerEntity> linked = customerRepository.findByAuthUserIdOrderByPrimaryForAccountDescCreatedAtAsc(authUserId);
        if (linked.isEmpty()) {
            throw new ResourceNotFoundException(
                    ErrorCode.CUSTOMER_NOT_FOUND,
                    "No customer profile is linked to the current user account"
            );
        }
        return linked.get(0);
    }

    @Transactional(readOnly = true)
    public CustomerSummaryResponse getCustomerSummary(UUID customerId) {
        String key = CacheConstants.SUMMARY_PREFIX + customerId;
        return cacheService.getOrLoad(
                key,
                CustomerSummaryResponse.class,
                customerProperties.getCache().getSummaryTtl(),
                customerProperties.getCache().getJitterSeconds(),
                () -> customerRepository.findById(customerId)
                        .map(CustomerSummaryResponse::from)
                        .orElseThrow(() -> new ResourceNotFoundException(
                                ErrorCode.CUSTOMER_NOT_FOUND,
                                "Customer not found"
                        ))
        );
    }

    @Transactional(readOnly = true)
    public Page<CustomerSummaryResponse> searchCustomers(
            CustomerStatus status,
            CustomerType customerType,
            Boolean linked,
            String search,
            Pageable pageable
    ) {
        String normalizedSearch = trimToNull(search);
        boolean hasSearch = normalizedSearch != null;
        String searchPattern = hasSearch ? "%" + normalizedSearch.toLowerCase(Locale.ROOT) + "%" : "";

        Pageable sanitizedPageable = sanitizePageable(pageable);

        return customerRepository.searchCustomerSummaries(
                status != null,
                status != null ? status : CustomerStatus.ACTIVE,
                customerType != null,
                customerType != null ? customerType : CustomerType.INDIVIDUAL,
                linked != null,
                Boolean.TRUE.equals(linked),
                hasSearch,
                searchPattern,
                sanitizedPageable
        );
    }

    @Transactional(readOnly = true)
    public Page<CustomerStatusHistoryResponse> getCustomerHistory(UUID customerId, Pageable pageable) {
        if (!customerRepository.existsById(customerId)) {
            throw new ResourceNotFoundException(ErrorCode.CUSTOMER_NOT_FOUND, "Customer not found");
        }
        Pageable bounded = PageRequest.of(
                Math.max(pageable.getPageNumber(), 0),
                Math.min(Math.max(pageable.getPageSize(), 1), 100)
        );
        return historyRepository.findByCustomerIdOrderByChangedAtDesc(customerId, bounded)
                .map(CustomerStatusHistoryResponse::from);
    }

    public CustomerResponse updateCustomer(UUID customerId, UpdateCustomerRequest request, UUID actorUserId) {
        CustomerResponse updated = transactionTemplate.execute(tx -> {
            CustomerEntity entity = findEntity(customerId);
            if (request.version() != null && !request.version().equals(entity.getVersion())) {
                throw new ConflictException(ErrorCode.DATA_CONFLICT, "Customer record was modified concurrently");
            }

            String normalizedEmail = normalizeEmail(request.email());
            if (normalizedEmail != null && customerRepository.existsByEmailIgnoreCaseAndIdNot(normalizedEmail, customerId)) {
                throw new ConflictException(
                        ErrorCode.CUSTOMER_ALREADY_EXISTS,
                        "Another customer record already uses this email"
                );
            }

            if (entity.getAuthUserId() != null && request.customerType() == CustomerType.GUEST) {
                throw new ValidationException("Account-linked customers cannot be downgraded to GUEST");
            }

            String previousSummary = entity.getFullName() + "|" + entity.getEmail() + "|" + entity.getCustomerType();
            entity.setCustomerType(request.customerType());
            entity.setFullName(request.fullName().trim());
            entity.setCompanyName(trimToNull(request.companyName()));
            entity.setEmail(normalizedEmail);
            entity.setPhoneNumber(normalizePhone(request.phoneNumber()));
            if (request.preferredLanguage() != null) {
                entity.setPreferredLanguage(normalizeLanguage(request.preferredLanguage()));
            }
            if (request.marketingOptIn() != null) {
                entity.setMarketingOptIn(request.marketingOptIn());
            }
            entity.setNotes(trimToNull(request.notes()));
            recomputeProfileCompleted(entity);

            CustomerEntity saved = persistUniqueEmailSafe(entity);
            recordHistory(
                    customerId,
                    CustomerHistoryAction.PROFILE_UPDATED,
                    previousSummary,
                    saved.getFullName() + "|" + saved.getEmail() + "|" + saved.getCustomerType(),
                    "Customer profile updated",
                    actorUserId
            );
            enqueueCustomerEvent(saved, MessagingConstants.EVENT_CUSTOMER_UPDATED, MessagingConstants.ROUTING_CUSTOMER_UPDATED);
            return CustomerResponse.from(saved);
        });
        evictSummaryCache(customerId);
        return updated;
    }

    public CustomerResponse patchCustomer(UUID customerId, PatchCustomerRequest request, UUID actorUserId) {
        CustomerResponse updated = transactionTemplate.execute(tx -> {
            CustomerEntity entity = findEntity(customerId);
            if (request.version() != null && !request.version().equals(entity.getVersion())) {
                throw new ConflictException(ErrorCode.DATA_CONFLICT, "Customer record was modified concurrently");
            }

            String previousSummary = entity.getFullName() + "|" + entity.getEmail();

            if (request.customerType() != null) {
                if (entity.getAuthUserId() != null && request.customerType() == CustomerType.GUEST) {
                    throw new ValidationException("Account-linked customers cannot be downgraded to GUEST");
                }
                entity.setCustomerType(request.customerType());
            }
            if (request.fullName() != null) {
                if (request.fullName().isBlank()) {
                    throw new ValidationException("Full name must not be blank");
                }
                entity.setFullName(request.fullName().trim());
            }
            if (request.companyName() != null) {
                entity.setCompanyName(trimToNull(request.companyName()));
            }
            if (request.email() != null) {
                String normalizedEmail = normalizeEmail(request.email());
                if (normalizedEmail != null && customerRepository.existsByEmailIgnoreCaseAndIdNot(normalizedEmail, customerId)) {
                    throw new ConflictException(
                            ErrorCode.CUSTOMER_ALREADY_EXISTS,
                            "Another customer record already uses this email"
                    );
                }
                entity.setEmail(normalizedEmail);
            }
            if (request.phoneNumber() != null) {
                entity.setPhoneNumber(normalizePhone(request.phoneNumber()));
            }
            if (request.preferredLanguage() != null) {
                entity.setPreferredLanguage(normalizeLanguage(request.preferredLanguage()));
            }
            if (request.marketingOptIn() != null) {
                entity.setMarketingOptIn(request.marketingOptIn());
            }
            if (request.notes() != null) {
                entity.setNotes(trimToNull(request.notes()));
            }
            recomputeProfileCompleted(entity);

            CustomerEntity saved = persistUniqueEmailSafe(entity);
            recordHistory(
                    customerId,
                    CustomerHistoryAction.PROFILE_UPDATED,
                    previousSummary,
                    saved.getFullName() + "|" + saved.getEmail(),
                    "Customer profile partially updated",
                    actorUserId
            );
            enqueueCustomerEvent(saved, MessagingConstants.EVENT_CUSTOMER_UPDATED, MessagingConstants.ROUTING_CUSTOMER_UPDATED);
            return CustomerResponse.from(saved);
        });
        evictSummaryCache(customerId);
        return updated;
    }

    public CustomerResponse updateCustomerStatus(UUID customerId, UpdateCustomerStatusRequest request, UUID actorUserId) {
        CustomerResponse updated = transactionTemplate.execute(tx -> {
            CustomerEntity entity = findEntity(customerId);
            if (request.version() != null && !request.version().equals(entity.getVersion())) {
                throw new ConflictException(ErrorCode.DATA_CONFLICT, "Customer record was modified concurrently");
            }

            CustomerStatus previous = entity.getStatus();
            CustomerStatus target = request.status();
            CustomerPolicy.validateStatusTransition(previous, target);

            if (previous == target) {
                return CustomerResponse.from(entity);
            }

            entity.setStatus(target);
            CustomerEntity saved = customerRepository.saveAndFlush(entity);

            recordHistory(
                    customerId,
                    CustomerHistoryAction.STATUS_CHANGED,
                    previous.name(),
                    target.name(),
                    trimToNull(request.reason()),
                    actorUserId
            );
            enqueueCustomerEvent(saved, resolveStatusEventType(target), resolveStatusRoutingKey(target));
            return CustomerResponse.from(saved);
        });
        evictSummaryCache(customerId);
        return updated;
    }

    /**
     * Verifies Auth Service account before opening the DB lock to link a customer record.
     * Prevents stealing an already-linked customer assigned to a different authUserId.
     */
    public CustomerResponse linkAccount(UUID customerId, LinkCustomerAccountRequest request, UUID actorUserId) {
        AuthAccountPort.AuthAccountSnapshot authSnapshot = authAccountPort.findAccount(request.authUserId());
        UserProfilePort.UserProfileSnapshot profileSnapshot = userProfilePort.findProfile(request.authUserId());
        AccountLifecycleState syncedAccountStatus = resolveAccountStatus(request.authUserId(), authSnapshot);

        CustomerResponse linked = transactionTemplate.execute(tx -> {
            CustomerEntity entity = customerRepository.findByIdForUpdate(customerId)
                    .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.CUSTOMER_NOT_FOUND, "Customer not found"));

            if (entity.getAuthUserId() != null && !entity.getAuthUserId().equals(request.authUserId())) {
                throw new ConflictException(
                        ErrorCode.ACCOUNT_ALREADY_LINKED,
                        "Customer record is already linked to a different user account"
                );
            }

            boolean requestedPrimary = Boolean.TRUE.equals(request.primaryForAccount());
            boolean hasOtherPrimary = customerRepository.existsByAuthUserIdAndPrimaryForAccountTrueAndIdNot(
                    request.authUserId(), customerId
            );
            boolean makePrimary = requestedPrimary || !hasOtherPrimary;
            if (makePrimary) {
                customerRepository.clearPrimaryForAccountExcept(request.authUserId(), customerId);
            }

            String prev = entity.getAuthUserId() != null ? entity.getAuthUserId().toString() : "UNLINKED";
            entity.setAuthUserId(request.authUserId());
            if (profileSnapshot != null) {
                entity.setUserProfileId(profileSnapshot.userId());
            }
            if (entity.getCustomerType() == CustomerType.GUEST) {
                entity.setCustomerType(CustomerType.INDIVIDUAL);
            }
            entity.setAccountStatus(syncedAccountStatus);
            entity.setPrimaryForAccount(makePrimary);

            CustomerEntity saved = customerRepository.saveAndFlush(entity);
            recordHistory(
                    customerId,
                    CustomerHistoryAction.ACCOUNT_LINKED,
                    prev,
                    request.authUserId().toString(),
                    trimToNull(request.reason()),
                    actorUserId
            );
            enqueueCustomerEvent(saved, MessagingConstants.EVENT_CUSTOMER_ACCOUNT_LINKED, MessagingConstants.ROUTING_CUSTOMER_ACCOUNT_LINKED);
            return CustomerResponse.from(saved);
        });
        evictSummaryCache(customerId);
        return linked;
    }

    public CustomerResponse unlinkAccount(UUID customerId, UUID actorUserId) {
        CustomerResponse unlinked = transactionTemplate.execute(tx -> {
            CustomerEntity entity = customerRepository.findByIdForUpdate(customerId)
                    .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.CUSTOMER_NOT_FOUND, "Customer not found"));

            if (entity.getAuthUserId() == null) {
                throw new ConflictException(
                        ErrorCode.INVALID_CUSTOMER_STATE,
                        "Customer record is not currently linked to any user account"
                );
            }

            UUID previousAuthUserId = entity.getAuthUserId();
            boolean wasPrimary = entity.isPrimaryForAccount();

            entity.setAuthUserId(null);
            entity.setUserProfileId(null);
            entity.setAccountStatus(AccountLifecycleState.UNLINKED);
            entity.setPrimaryForAccount(false);

            CustomerEntity saved = customerRepository.saveAndFlush(entity);

            if (wasPrimary) {
                List<CustomerEntity> remaining = customerRepository.findByAuthUserIdOrderByPrimaryForAccountDescCreatedAtAsc(previousAuthUserId);
                if (!remaining.isEmpty()) {
                    CustomerEntity replacementPrimary = remaining.get(0);
                    replacementPrimary.setPrimaryForAccount(true);
                    customerRepository.saveAndFlush(replacementPrimary);
                }
            }

            recordHistory(
                    customerId,
                    CustomerHistoryAction.ACCOUNT_UNLINKED,
                    previousAuthUserId.toString(),
                    "UNLINKED",
                    "Account unlinked from customer record",
                    actorUserId
            );
            enqueueCustomerEvent(saved, MessagingConstants.EVENT_CUSTOMER_ACCOUNT_UNLINKED, MessagingConstants.ROUTING_CUSTOMER_ACCOUNT_UNLINKED);
            return CustomerResponse.from(saved);
        });
        evictSummaryCache(customerId);
        return unlinked;
    }

    public void evictSummaryCache(UUID customerId) {
        if (customerId != null) {
            cacheService.evict(CacheConstants.SUMMARY_PREFIX + customerId);
        }
    }

    private void recomputeProfileCompleted(CustomerEntity entity) {
        boolean hasAddress = addressRepository.existsByCustomerIdAndActiveTrue(entity.getId());
        entity.setProfileCompleted(CustomerPolicy.isProfileComplete(
                entity.getFullName(),
                entity.getEmail(),
                entity.getPhoneNumber(),
                hasAddress
        ));
    }

    private CustomerEntity findEntity(UUID customerId) {
        return customerRepository.findById(customerId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        ErrorCode.CUSTOMER_NOT_FOUND,
                        "Customer not found"
                ));
    }

    private CustomerEntity persistUniqueEmailSafe(CustomerEntity entity) {
        try {
            return customerRepository.saveAndFlush(entity);
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException(
                    ErrorCode.CUSTOMER_ALREADY_EXISTS,
                    "Customer record conflicted with an existing unique email or code"
            );
        }
    }

    private AccountLifecycleState resolveAccountStatus(
            UUID authUserId,
            AuthAccountPort.AuthAccountSnapshot snapshot
    ) {
        if (authUserId == null) {
            return AccountLifecycleState.UNLINKED;
        }
        if (snapshot == null || snapshot.status() == null) {
            return AccountLifecycleState.ACTIVE;
        }
        try {
            return AccountLifecycleState.valueOf(snapshot.status().trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return AccountLifecycleState.PENDING_VERIFICATION;
        }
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
        history.setPreviousValue(truncate(previousValue, 250));
        history.setNewValue(truncate(newValue, 250));
        history.setReason(truncate(reason, 250));
        history.setChangedBy(changedBy);
        history.setChangedAt(clock.instant());
        historyRepository.save(history);
    }

    private void enqueueCustomerEvent(CustomerEntity customer, String eventType, String routingKey) {
        Map<String, Object> payload = new java.util.LinkedHashMap<>();
        payload.put("customerId", customer.getId());
        payload.put("authUserId", customer.getAuthUserId() != null ? customer.getAuthUserId().toString() : "");
        payload.put("customerCode", customer.getCustomerCode());
        payload.put("customerType", customer.getCustomerType().name());
        payload.put("fullName", customer.getFullName());
        if (customer.getEmail() != null && !customer.getEmail().isBlank()) {
            payload.put("email", customer.getEmail());
        }
        payload.put("status", customer.getStatus().name());
        payload.put("accountStatus", customer.getAccountStatus().name());
        payload.put("occurredAt", clock.instant().toString());
        outboxPort.enqueueEvent(
                customer.getId(),
                eventType,
                routingKey,
                MDC.get(SecurityConstants.MDC_TRACE_ID),
                payload
        );
    }

    private String resolveStatusEventType(CustomerStatus target) {
        return switch (target) {
            case ACTIVE -> MessagingConstants.EVENT_CUSTOMER_ACTIVATED;
            case SUSPENDED -> MessagingConstants.EVENT_CUSTOMER_SUSPENDED;
            case INACTIVE -> MessagingConstants.EVENT_CUSTOMER_DEACTIVATED;
            default -> MessagingConstants.EVENT_CUSTOMER_UPDATED;
        };
    }

    private String resolveStatusRoutingKey(CustomerStatus target) {
        return switch (target) {
            case ACTIVE -> MessagingConstants.ROUTING_CUSTOMER_ACTIVATED;
            case SUSPENDED -> MessagingConstants.ROUTING_CUSTOMER_SUSPENDED;
            case INACTIVE -> MessagingConstants.ROUTING_CUSTOMER_DEACTIVATED;
            default -> MessagingConstants.ROUTING_CUSTOMER_UPDATED;
        };
    }

    private UUID extractActorUserId(Authentication authentication) {
        if (authentication != null && authentication.getPrincipal() instanceof AuthenticatedUser user) {
            return user.userId();
        }
        return null;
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
            sort = Sort.by(Sort.Direction.DESC, "createdAt");
        }
        return PageRequest.of(page, size, sort);
    }

    private String normalizeEmail(String email) {
        String trimmed = trimToNull(email);
        return trimmed != null ? trimmed.toLowerCase(Locale.ROOT) : null;
    }

    private String normalizePhone(String phone) {
        return trimToNull(phone);
    }

    private String normalizeLanguage(String lang) {
        String trimmed = trimToNull(lang);
        return trimmed != null ? trimmed : "en";
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String truncate(String value, int maxLen) {
        if (value == null || value.length() <= maxLen) {
            return value;
        }
        return value.substring(0, maxLen);
    }
}
