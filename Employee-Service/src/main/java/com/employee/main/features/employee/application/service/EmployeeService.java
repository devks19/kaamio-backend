package com.employee.main.features.employee.application.service;

import com.employee.main.features.employee.api.dto.request.CreateEmployeeRequest;
import com.employee.main.features.employee.api.dto.request.PatchEmployeeRequest;
import com.employee.main.features.employee.api.dto.request.UpdateEmployeeRequest;
import com.employee.main.features.employee.api.dto.request.UpdateEmploymentStatusRequest;
import com.employee.main.features.employee.api.dto.response.EmployeeResponse;
import com.employee.main.features.employee.api.dto.response.EmployeeSummaryResponse;
import com.employee.main.features.employee.api.dto.response.EmploymentHistoryResponse;
import com.employee.main.features.employee.application.port.out.AuthAccountPort;
import com.employee.main.features.employee.application.port.out.EmployeeOutboxPort;
import com.employee.main.features.employee.application.port.out.UserProfilePort;
import com.employee.main.features.employee.domain.enums.AccountLifecycleState;
import com.employee.main.features.employee.domain.enums.EmployeeHistoryAction;
import com.employee.main.features.employee.domain.enums.EmploymentStatus;
import com.employee.main.features.employee.domain.enums.EmploymentType;
import com.employee.main.features.employee.domain.policy.EmploymentPolicy;
import com.employee.main.features.employee.infrastructure.persistence.entity.EmployeeEntity;
import com.employee.main.features.employee.infrastructure.persistence.entity.EmploymentHistoryEntity;
import com.employee.main.features.employee.infrastructure.persistence.repository.JpaEmployeeRepository;
import com.employee.main.features.employee.infrastructure.persistence.repository.JpaEmploymentHistoryRepository;
import com.employee.main.features.organization.infrastructure.persistence.entity.DepartmentEntity;
import com.employee.main.features.organization.infrastructure.persistence.entity.DesignationEntity;
import com.employee.main.features.organization.infrastructure.persistence.repository.JpaDepartmentRepository;
import com.employee.main.features.organization.infrastructure.persistence.repository.JpaDesignationRepository;
import com.employee.main.infrastructure.cache.TwoLevelCacheService;
import com.employee.main.infrastructure.config.EmployeeProperties;
import com.employee.main.infrastructure.security.SecurityAccessEvaluator;
import com.employee.main.shared.constants.CacheConstants;
import com.employee.main.shared.constants.MessagingConstants;
import com.employee.main.shared.constants.SecurityConstants;
import com.employee.main.shared.exception.ConflictException;
import com.employee.main.shared.exception.ErrorCode;
import com.employee.main.shared.exception.ResourceNotFoundException;
import com.employee.main.shared.exception.ValidationException;
import org.slf4j.MDC;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class EmployeeService {

    private static final UUID PLACEHOLDER_UUID = new UUID(0L, 0L);
    private static final Set<String> ALLOWED_SORT_FIELDS = Set.of(
            "createdAt", "fullName", "employeeCode", "joiningDate", "workEmail"
    );

    private final JpaEmployeeRepository employeeRepository;
    private final JpaEmploymentHistoryRepository historyRepository;
    private final JpaDepartmentRepository departmentRepository;
    private final JpaDesignationRepository designationRepository;
    private final EmployeeCodeGenerator codeGenerator;
    private final AuthAccountPort authAccountPort;
    private final UserProfilePort userProfilePort;
    private final EmployeeOutboxPort outboxPort;
    private final TwoLevelCacheService cacheService;
    private final EmployeeProperties employeeProperties;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    public EmployeeService(
            JpaEmployeeRepository employeeRepository,
            JpaEmploymentHistoryRepository historyRepository,
            JpaDepartmentRepository departmentRepository,
            JpaDesignationRepository designationRepository,
            EmployeeCodeGenerator codeGenerator,
            AuthAccountPort authAccountPort,
            UserProfilePort userProfilePort,
            EmployeeOutboxPort outboxPort,
            TwoLevelCacheService cacheService,
            EmployeeProperties employeeProperties,
            TransactionTemplate transactionTemplate,
            Clock clock,
            SecurityAccessEvaluator securityAccessEvaluator
    ) {
        this.employeeRepository = employeeRepository;
        this.historyRepository = historyRepository;
        this.departmentRepository = departmentRepository;
        this.designationRepository = designationRepository;
        this.codeGenerator = codeGenerator;
        this.authAccountPort = authAccountPort;
        this.userProfilePort = userProfilePort;
        this.outboxPort = outboxPort;
        this.cacheService = cacheService;
        this.employeeProperties = employeeProperties;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
        securityAccessEvaluator.registerOwnershipResolver(employeeRepository::existsByIdAndAuthUserId);
    }

    /**
     * External Auth/User lookups run BEFORE opening the database transaction so DB locks
     * are never held across remote HTTP calls.
     */
    public EmployeeResponse createEmployee(CreateEmployeeRequest request, UUID actorUserId) {
        AuthAccountPort.AuthAccountSnapshot authSnapshot = authAccountPort.findAccount(request.authUserId());
        UserProfilePort.UserProfileSnapshot profileSnapshot = userProfilePort.findProfile(request.authUserId());

        AccountLifecycleState initialAccountStatus = resolveInitialAccountStatus(authSnapshot);
        UUID resolvedUserProfileId = request.userProfileId() != null
                ? request.userProfileId()
                : (profileSnapshot != null ? profileSnapshot.userId() : null);

        EmployeeResponse created = transactionTemplate.execute(status -> {
            if (employeeRepository.existsByAuthUserId(request.authUserId())) {
                throw new ConflictException(
                        ErrorCode.EMPLOYEE_ALREADY_EXISTS,
                        "An employee record already exists for this authUserId"
                );
            }
            String normalizedEmail = request.workEmail().trim().toLowerCase(Locale.ROOT);
            if (employeeRepository.existsByWorkEmailIgnoreCase(normalizedEmail)) {
                throw new ConflictException(
                        ErrorCode.EMPLOYEE_ALREADY_EXISTS,
                        "An employee record already exists with this work email"
                );
            }

            DepartmentEntity department = resolveDepartment(request.departmentId());
            DesignationEntity designation = resolveDesignation(request.designationId());
            UUID employeeId = UUID.randomUUID();

            if (request.managerId() != null) {
                EmployeeEntity manager = employeeRepository.findByIdForUpdate(request.managerId())
                        .orElseThrow(() -> new ResourceNotFoundException(
                                ErrorCode.EMPLOYEE_NOT_FOUND,
                                "Reporting manager employee not found"
                        ));
                EmploymentPolicy.validateManagerEligibility(
                        employeeId,
                        manager.getId(),
                        manager.getEmploymentStatus(),
                        manager.getAccountStatus()
                );
            }

            EmploymentStatus initialStatus = request.employmentStatus() != null
                    ? request.employmentStatus()
                    : EmploymentStatus.ACTIVE;
            if (initialStatus == EmploymentStatus.TERMINATED || initialStatus == EmploymentStatus.RESIGNED) {
                throw new ValidationException("New employee cannot be onboarded directly as " + initialStatus);
            }

            EmployeeEntity entity = new EmployeeEntity();
            entity.setId(employeeId);
            entity.setAuthUserId(request.authUserId());
            entity.setUserProfileId(resolvedUserProfileId);
            entity.setEmployeeCode(codeGenerator.nextCode());
            entity.setWorkEmail(normalizedEmail);
            entity.setFullName(request.fullName().trim());
            entity.setJobTitle(trimToNull(request.jobTitle()));
            entity.setDepartment(department);
            entity.setDesignation(designation);
            entity.setManagerId(request.managerId());
            entity.setEmploymentType(request.employmentType());
            entity.setEmploymentStatus(initialStatus);
            entity.setAccountStatus(initialAccountStatus);
            entity.setJoiningDate(request.joiningDate());
            entity.setWorkLocation(trimToNull(request.workLocation()));

            EmployeeEntity saved;
            try {
                saved = employeeRepository.saveAndFlush(entity);
            } catch (DataIntegrityViolationException ex) {
                throw new ConflictException(
                        ErrorCode.EMPLOYEE_ALREADY_EXISTS,
                        "Employee creation conflicted with an existing employee record"
                );
            }

            recordHistory(
                    saved.getId(),
                    EmployeeHistoryAction.CREATED,
                    null,
                    saved.getEmployeeCode() + ":" + saved.getEmploymentStatus().name(),
                    "Employee onboarded",
                    actorUserId
            );

            enqueueLifecycleEvent(
                    saved,
                    MessagingConstants.EVENT_EMPLOYEE_CREATED,
                    MessagingConstants.ROUTING_EMPLOYEE_CREATED
            );

            return EmployeeResponse.from(saved);
        });

        if (created != null) {
            evictSummaryCache(created.employeeId());
        }
        return created;
    }

    @Transactional(readOnly = true)
    public EmployeeResponse getEmployeeById(UUID employeeId) {
        EmployeeEntity entity = employeeRepository.findByIdWithOrg(employeeId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        ErrorCode.EMPLOYEE_NOT_FOUND,
                        "Employee not found"
                ));
        return EmployeeResponse.from(entity);
    }

    @Transactional(readOnly = true)
    public EmployeeResponse getEmployeeByCode(String employeeCode) {
        EmployeeEntity entity = employeeRepository.findByEmployeeCodeWithOrg(employeeCode.trim())
                .orElseThrow(() -> new ResourceNotFoundException(
                        ErrorCode.EMPLOYEE_NOT_FOUND,
                        "Employee not found for code: " + employeeCode
                ));
        return EmployeeResponse.from(entity);
    }

    @Transactional(readOnly = true)
    public EmployeeResponse getEmployeeByAuthUserId(UUID authUserId) {
        EmployeeEntity entity = employeeRepository.findByAuthUserIdWithOrg(authUserId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        ErrorCode.EMPLOYEE_NOT_FOUND,
                        "Employee profile not found for current user"
                ));
        return EmployeeResponse.from(entity);
    }

    @Transactional(readOnly = true)
    public EmployeeSummaryResponse getEmployeeSummary(UUID employeeId) {
        String key = CacheConstants.SUMMARY_PREFIX + employeeId;
        return cacheService.getOrLoad(
                key,
                EmployeeSummaryResponse.class,
                employeeProperties.getCache().getSummaryTtl(),
                employeeProperties.getCache().getJitterSeconds(),
                () -> employeeRepository.findByIdWithOrg(employeeId)
                        .map(EmployeeSummaryResponse::from)
                        .orElseThrow(() -> new ResourceNotFoundException(
                                ErrorCode.EMPLOYEE_NOT_FOUND,
                                "Employee not found"
                        ))
        );
    }

    @Transactional(readOnly = true)
    public Page<EmployeeSummaryResponse> searchEmployees(
            EmploymentStatus status,
            UUID departmentId,
            UUID designationId,
            EmploymentType employmentType,
            String search,
            Pageable pageable
    ) {
        String normalizedSearch = trimToNull(search);
        boolean hasSearch = normalizedSearch != null;
        String searchPattern = hasSearch ? "%" + normalizedSearch.toLowerCase(Locale.ROOT) + "%" : "";

        Pageable sanitizedPageable = sanitizePageable(pageable);

        return employeeRepository.searchEmployeeSummaries(
                status != null,
                status != null ? status : EmploymentStatus.ACTIVE,
                departmentId != null,
                departmentId != null ? departmentId : PLACEHOLDER_UUID,
                designationId != null,
                designationId != null ? designationId : PLACEHOLDER_UUID,
                employmentType != null,
                employmentType != null ? employmentType : EmploymentType.FULL_TIME,
                hasSearch,
                searchPattern,
                sanitizedPageable
        );
    }

    @Transactional(readOnly = true)
    public Page<EmploymentHistoryResponse> getEmploymentHistory(UUID employeeId, Pageable pageable) {
        if (!employeeRepository.existsById(employeeId)) {
            throw new ResourceNotFoundException(ErrorCode.EMPLOYEE_NOT_FOUND, "Employee not found");
        }
        Pageable bounded = PageRequest.of(
                Math.max(pageable.getPageNumber(), 0),
                Math.min(Math.max(pageable.getPageSize(), 1), 100)
        );
        return historyRepository.findByEmployeeIdOrderByChangedAtDesc(employeeId, bounded)
                .map(EmploymentHistoryResponse::from);
    }

    public EmployeeResponse updateEmployee(UUID employeeId, UpdateEmployeeRequest request, UUID actorUserId) {
        EmployeeResponse updated = transactionTemplate.execute(tx -> {
            EmployeeEntity entity = employeeRepository.findByIdWithOrg(employeeId)
                    .orElseThrow(() -> new ResourceNotFoundException(
                            ErrorCode.EMPLOYEE_NOT_FOUND,
                            "Employee not found"
                    ));
            if (request.version() != null && !request.version().equals(entity.getVersion())) {
                throw new ConflictException(ErrorCode.DATA_CONFLICT, "Employee record was modified concurrently");
            }

            String normalizedEmail = request.workEmail().trim().toLowerCase(Locale.ROOT);
            if (employeeRepository.existsByWorkEmailIgnoreCaseAndIdNot(normalizedEmail, employeeId)) {
                throw new ConflictException(
                        ErrorCode.EMPLOYEE_ALREADY_EXISTS,
                        "Another employee record already uses this work email"
                );
            }

            String previousSummary = entity.getFullName() + "|" + entity.getWorkEmail() + "|" + entity.getEmploymentType();
            entity.setWorkEmail(normalizedEmail);
            entity.setFullName(request.fullName().trim());
            entity.setJobTitle(trimToNull(request.jobTitle()));
            entity.setEmploymentType(request.employmentType());
            entity.setJoiningDate(request.joiningDate());
            entity.setWorkLocation(trimToNull(request.workLocation()));

            EmployeeEntity saved = persistUniqueEmailSafe(entity);
            recordHistory(
                    saved.getId(),
                    EmployeeHistoryAction.PROFILE_UPDATED,
                    previousSummary,
                    saved.getFullName() + "|" + saved.getWorkEmail() + "|" + saved.getEmploymentType(),
                    "Employee profile updated",
                    actorUserId
            );
            enqueueLifecycleEvent(
                    saved,
                    MessagingConstants.EVENT_EMPLOYEE_UPDATED,
                    MessagingConstants.ROUTING_EMPLOYEE_UPDATED
            );
            return EmployeeResponse.from(saved);
        });
        evictSummaryCache(employeeId);
        return updated;
    }

    public EmployeeResponse patchEmployee(UUID employeeId, PatchEmployeeRequest request, UUID actorUserId) {
        EmployeeResponse updated = transactionTemplate.execute(tx -> {
            EmployeeEntity entity = employeeRepository.findByIdWithOrg(employeeId)
                    .orElseThrow(() -> new ResourceNotFoundException(
                            ErrorCode.EMPLOYEE_NOT_FOUND,
                            "Employee not found"
                    ));
            if (request.version() != null && !request.version().equals(entity.getVersion())) {
                throw new ConflictException(ErrorCode.DATA_CONFLICT, "Employee record was modified concurrently");
            }

            String previousSummary = entity.getFullName() + "|" + entity.getWorkEmail();

            if (request.workEmail() != null) {
                if (request.workEmail().isBlank()) {
                    throw new ValidationException("Work email must not be blank");
                }
                String normalizedEmail = request.workEmail().trim().toLowerCase(Locale.ROOT);
                if (employeeRepository.existsByWorkEmailIgnoreCaseAndIdNot(normalizedEmail, employeeId)) {
                    throw new ConflictException(
                            ErrorCode.EMPLOYEE_ALREADY_EXISTS,
                            "Another employee record already uses this work email"
                    );
                }
                entity.setWorkEmail(normalizedEmail);
            }
            if (request.fullName() != null) {
                if (request.fullName().isBlank()) {
                    throw new ValidationException("Full name must not be blank");
                }
                entity.setFullName(request.fullName().trim());
            }
            if (request.jobTitle() != null) {
                entity.setJobTitle(trimToNull(request.jobTitle()));
            }
            if (request.employmentType() != null) {
                entity.setEmploymentType(request.employmentType());
            }
            if (request.joiningDate() != null) {
                entity.setJoiningDate(request.joiningDate());
            }
            if (request.workLocation() != null) {
                entity.setWorkLocation(trimToNull(request.workLocation()));
            }

            EmployeeEntity saved = persistUniqueEmailSafe(entity);
            recordHistory(
                    saved.getId(),
                    EmployeeHistoryAction.PROFILE_UPDATED,
                    previousSummary,
                    saved.getFullName() + "|" + saved.getWorkEmail(),
                    "Employee profile partially updated",
                    actorUserId
            );
            enqueueLifecycleEvent(
                    saved,
                    MessagingConstants.EVENT_EMPLOYEE_UPDATED,
                    MessagingConstants.ROUTING_EMPLOYEE_UPDATED
            );
            return EmployeeResponse.from(saved);
        });
        evictSummaryCache(employeeId);
        return updated;
    }

    public EmployeeResponse updateEmploymentStatus(
            UUID employeeId,
            UpdateEmploymentStatusRequest request,
            UUID actorUserId
    ) {
        EmployeeResponse updated = transactionTemplate.execute(tx -> {
            EmployeeEntity entity = employeeRepository.findByIdWithOrg(employeeId)
                    .orElseThrow(() -> new ResourceNotFoundException(
                            ErrorCode.EMPLOYEE_NOT_FOUND,
                            "Employee not found"
                    ));
            if (request.version() != null && !request.version().equals(entity.getVersion())) {
                throw new ConflictException(ErrorCode.DATA_CONFLICT, "Employee record was modified concurrently");
            }

            EmploymentStatus previous = entity.getEmploymentStatus();
            EmploymentStatus target = request.status();
            EmploymentPolicy.validateStatusTransition(previous, target);

            if (previous == target) {
                return EmployeeResponse.from(entity);
            }

            entity.setEmploymentStatus(target);
            if (target == EmploymentStatus.TERMINATED || target == EmploymentStatus.RESIGNED) {
                entity.setTerminationDate(
                        request.effectiveDate() != null ? request.effectiveDate() : clock.instant().atZone(java.time.ZoneOffset.UTC).toLocalDate()
                );
            }

            EmployeeEntity saved = employeeRepository.saveAndFlush(entity);
            recordHistory(
                    saved.getId(),
                    EmployeeHistoryAction.STATUS_CHANGED,
                    previous.name(),
                    target.name(),
                    trimToNull(request.reason()),
                    actorUserId
            );

            String eventType = resolveStatusEventType(target);
            String routingKey = resolveStatusRoutingKey(target);
            enqueueLifecycleEvent(saved, eventType, routingKey);
            return EmployeeResponse.from(saved);
        });
        evictSummaryCache(employeeId);
        return updated;
    }

    public void evictSummaryCache(UUID employeeId) {
        if (employeeId != null) {
            cacheService.evict(CacheConstants.SUMMARY_PREFIX + employeeId);
        }
    }

    private EmployeeEntity persistUniqueEmailSafe(EmployeeEntity entity) {
        try {
            return employeeRepository.saveAndFlush(entity);
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException(
                    ErrorCode.EMPLOYEE_ALREADY_EXISTS,
                    "Another employee record already uses this work email"
            );
        }
    }

    private DepartmentEntity resolveDepartment(UUID departmentId) {
        if (departmentId == null) {
            return null;
        }
        DepartmentEntity dept = departmentRepository.findById(departmentId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.DEPARTMENT_NOT_FOUND, "Department not found"));
        if (!dept.isActive()) {
            throw new ConflictException(ErrorCode.INVALID_EMPLOYMENT_STATE, "Cannot assign an inactive department");
        }
        return dept;
    }

    private DesignationEntity resolveDesignation(UUID designationId) {
        if (designationId == null) {
            return null;
        }
        DesignationEntity desig = designationRepository.findById(designationId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.DESIGNATION_NOT_FOUND, "Designation not found"));
        if (!desig.isActive()) {
            throw new ConflictException(ErrorCode.INVALID_EMPLOYMENT_STATE, "Cannot assign an inactive designation");
        }
        return desig;
    }

    private AccountLifecycleState resolveInitialAccountStatus(AuthAccountPort.AuthAccountSnapshot snapshot) {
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
            UUID employeeId,
            EmployeeHistoryAction action,
            String previousValue,
            String newValue,
            String reason,
            UUID changedBy
    ) {
        EmploymentHistoryEntity history = new EmploymentHistoryEntity();
        history.setId(UUID.randomUUID());
        history.setEmployeeId(employeeId);
        history.setAction(action);
        history.setPreviousValue(truncate(previousValue, 250));
        history.setNewValue(truncate(newValue, 250));
        history.setReason(truncate(reason, 250));
        history.setChangedBy(changedBy);
        history.setChangedAt(clock.instant());
        historyRepository.save(history);
    }

    private void enqueueLifecycleEvent(EmployeeEntity employee, String eventType, String routingKey) {
        outboxPort.enqueueEvent(
                employee.getId(),
                eventType,
                routingKey,
                MDC.get(SecurityConstants.MDC_TRACE_ID),
                Map.of(
                        "employeeId", employee.getId(),
                        "authUserId", employee.getAuthUserId(),
                        "employeeCode", employee.getEmployeeCode(),
                        "workEmail", employee.getWorkEmail(),
                        "fullName", employee.getFullName(),
                        "employmentStatus", employee.getEmploymentStatus().name(),
                        "accountStatus", employee.getAccountStatus().name(),
                        "occurredAt", clock.instant().toString()
                )
        );
    }

    private String resolveStatusEventType(EmploymentStatus target) {
        return switch (target) {
            case ACTIVE -> MessagingConstants.EVENT_EMPLOYEE_ACTIVATED;
            case SUSPENDED, TERMINATED, RESIGNED -> MessagingConstants.EVENT_EMPLOYEE_DEACTIVATED;
            default -> MessagingConstants.EVENT_EMPLOYEE_UPDATED;
        };
    }

    private String resolveStatusRoutingKey(EmploymentStatus target) {
        return switch (target) {
            case ACTIVE -> MessagingConstants.ROUTING_EMPLOYEE_ACTIVATED;
            case SUSPENDED, TERMINATED, RESIGNED -> MessagingConstants.ROUTING_EMPLOYEE_DEACTIVATED;
            default -> MessagingConstants.ROUTING_EMPLOYEE_UPDATED;
        };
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
