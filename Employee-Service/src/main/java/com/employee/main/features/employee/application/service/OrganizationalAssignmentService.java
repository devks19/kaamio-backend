package com.employee.main.features.employee.application.service;

import com.employee.main.features.employee.api.dto.request.AssignDepartmentRequest;
import com.employee.main.features.employee.api.dto.request.AssignDesignationRequest;
import com.employee.main.features.employee.api.dto.request.AssignManagerRequest;
import com.employee.main.features.employee.api.dto.response.EmployeeHierarchyResponse;
import com.employee.main.features.employee.api.dto.response.EmployeeResponse;
import com.employee.main.features.employee.application.port.out.EmployeeOutboxPort;
import com.employee.main.features.employee.domain.enums.EmployeeHistoryAction;
import com.employee.main.features.employee.domain.enums.EmploymentStatus;
import com.employee.main.features.employee.domain.policy.EmploymentPolicy;
import com.employee.main.features.employee.infrastructure.persistence.entity.EmployeeEntity;
import com.employee.main.features.employee.infrastructure.persistence.entity.EmploymentHistoryEntity;
import com.employee.main.features.employee.infrastructure.persistence.repository.JpaEmployeeRepository;
import com.employee.main.features.employee.infrastructure.persistence.repository.JpaEmploymentHistoryRepository;
import com.employee.main.features.organization.infrastructure.persistence.entity.DepartmentEntity;
import com.employee.main.features.organization.infrastructure.persistence.entity.DesignationEntity;
import com.employee.main.features.organization.infrastructure.persistence.repository.JpaDepartmentRepository;
import com.employee.main.features.organization.infrastructure.persistence.repository.JpaDesignationRepository;
import com.employee.main.shared.constants.MessagingConstants;
import com.employee.main.shared.constants.SecurityConstants;
import com.employee.main.shared.exception.ConflictException;
import com.employee.main.shared.exception.ErrorCode;
import com.employee.main.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.ByteBuffer;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class OrganizationalAssignmentService {

    private final JpaEmployeeRepository employeeRepository;
    private final JpaEmploymentHistoryRepository historyRepository;
    private final JpaDepartmentRepository departmentRepository;
    private final JpaDesignationRepository designationRepository;
    private final EmployeeService employeeService;
    private final EmployeeOutboxPort outboxPort;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    public EmployeeResponse assignDepartment(UUID employeeId, AssignDepartmentRequest request, UUID actorUserId) {
        EmployeeResponse result = transactionTemplate.execute(tx -> {
            EmployeeEntity employee = employeeRepository.findByIdForUpdate(employeeId)
                    .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.EMPLOYEE_NOT_FOUND, "Employee not found"));
            if (request.version() != null && !request.version().equals(employee.getVersion())) {
                throw new ConflictException(ErrorCode.DATA_CONFLICT, "Employee record was modified concurrently");
            }

            DepartmentEntity department = departmentRepository.findById(request.departmentId())
                    .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.DEPARTMENT_NOT_FOUND, "Department not found"));
            if (!department.isActive()) {
                throw new ConflictException(ErrorCode.INVALID_EMPLOYMENT_STATE, "Cannot assign an inactive department");
            }

            String prev = employee.getDepartment() != null ? employee.getDepartment().getCode() : null;
            employee.setDepartment(department);
            EmployeeEntity saved = employeeRepository.saveAndFlush(employee);

            recordHistory(employeeId, EmployeeHistoryAction.DEPARTMENT_ASSIGNED, prev, department.getCode(), request.reason(), actorUserId);
            emitUpdatedEvent(saved);
            return EmployeeResponse.from(saved);
        });
        employeeService.evictSummaryCache(employeeId);
        return result;
    }

    public EmployeeResponse assignDesignation(UUID employeeId, AssignDesignationRequest request, UUID actorUserId) {
        EmployeeResponse result = transactionTemplate.execute(tx -> {
            EmployeeEntity employee = employeeRepository.findByIdForUpdate(employeeId)
                    .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.EMPLOYEE_NOT_FOUND, "Employee not found"));
            if (request.version() != null && !request.version().equals(employee.getVersion())) {
                throw new ConflictException(ErrorCode.DATA_CONFLICT, "Employee record was modified concurrently");
            }

            DesignationEntity designation = designationRepository.findById(request.designationId())
                    .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.DESIGNATION_NOT_FOUND, "Designation not found"));
            if (!designation.isActive()) {
                throw new ConflictException(ErrorCode.INVALID_EMPLOYMENT_STATE, "Cannot assign an inactive designation");
            }

            String prev = employee.getDesignation() != null ? employee.getDesignation().getCode() : null;
            employee.setDesignation(designation);
            EmployeeEntity saved = employeeRepository.saveAndFlush(employee);

            recordHistory(employeeId, EmployeeHistoryAction.DESIGNATION_ASSIGNED, prev, designation.getCode(), request.reason(), actorUserId);
            emitUpdatedEvent(saved);
            return EmployeeResponse.from(saved);
        });
        employeeService.evictSummaryCache(employeeId);
        return result;
    }

    /**
     * Locks both target employee and candidate manager in deterministic ascending UUID order
     * before executing the recursive ancestor CTE check so concurrent mutual reassignments cannot
     * deadlock or introduce cycles.
     */
    public EmployeeResponse assignManager(UUID employeeId, AssignManagerRequest request, UUID actorUserId) {
        UUID managerId = request.managerId();
        if (managerId != null && employeeId.equals(managerId)) {
            throw new ConflictException(ErrorCode.INVALID_MANAGER_ASSIGNMENT, "An employee cannot report to themselves");
        }

        EmployeeResponse result = transactionTemplate.execute(tx -> {
            if (managerId == null) {
                EmployeeEntity employee = employeeRepository.findByIdForUpdate(employeeId)
                        .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.EMPLOYEE_NOT_FOUND, "Employee not found"));
                if (request.version() != null && !request.version().equals(employee.getVersion())) {
                    throw new ConflictException(ErrorCode.DATA_CONFLICT, "Employee record was modified concurrently");
                }
                String prev = employee.getManagerId() != null ? employee.getManagerId().toString() : null;
                employee.setManagerId(null);
                EmployeeEntity saved = employeeRepository.saveAndFlush(employee);
                recordHistory(employeeId, EmployeeHistoryAction.MANAGER_ASSIGNED, prev, null, request.reason(), actorUserId);
                emitUpdatedEvent(saved);
                return EmployeeResponse.from(saved);
            }

            List<EmployeeEntity> lockedPair = employeeRepository.findAllByIdInLockedOrderById(List.of(employeeId, managerId));
            EmployeeEntity employee = null;
            EmployeeEntity manager = null;
            for (EmployeeEntity candidate : lockedPair) {
                if (employeeId.equals(candidate.getId())) {
                    employee = candidate;
                } else if (managerId.equals(candidate.getId())) {
                    manager = candidate;
                }
            }
            if (employee == null) {
                throw new ResourceNotFoundException(ErrorCode.EMPLOYEE_NOT_FOUND, "Employee not found");
            }
            if (manager == null) {
                throw new ResourceNotFoundException(ErrorCode.EMPLOYEE_NOT_FOUND, "Target manager employee not found");
            }
            if (request.version() != null && !request.version().equals(employee.getVersion())) {
                throw new ConflictException(ErrorCode.DATA_CONFLICT, "Employee record was modified concurrently");
            }

            EmploymentPolicy.validateManagerEligibility(
                    employee.getId(),
                    manager.getId(),
                    manager.getEmploymentStatus(),
                    manager.getAccountStatus()
            );

            List<Object[]> ancestorRows = employeeRepository.findManagementChainRaw(manager.getId());
            Set<UUID> ancestorIds = new HashSet<>();
            for (Object[] row : ancestorRows) {
                UUID ancestorId = toUuid(row[0]);
                if (ancestorId != null) {
                    ancestorIds.add(ancestorId);
                }
            }
            EmploymentPolicy.validateNoCircularReporting(employee.getId(), ancestorIds);

            String prev = employee.getManagerId() != null ? employee.getManagerId().toString() : null;
            employee.setManagerId(manager.getId());
            EmployeeEntity saved = employeeRepository.saveAndFlush(employee);

            recordHistory(employeeId, EmployeeHistoryAction.MANAGER_ASSIGNED, prev, manager.getId().toString(), request.reason(), actorUserId);
            emitUpdatedEvent(saved);
            return EmployeeResponse.from(saved);
        });
        employeeService.evictSummaryCache(employeeId);
        return result;
    }

    @Transactional(readOnly = true)
    public EmployeeHierarchyResponse getHierarchy(UUID employeeId) {
        EmployeeEntity root = employeeRepository.findById(employeeId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.EMPLOYEE_NOT_FOUND, "Employee not found"));

        List<Object[]> ancestorRows = employeeRepository.findManagementChainRaw(employeeId);
        List<EmployeeHierarchyResponse.HierarchyNode> managementChain = new ArrayList<>();
        for (Object[] row : ancestorRows) {
            UUID nodeId = toUuid(row[0]);
            if (!employeeId.equals(nodeId)) {
                int rawDepth = ((Number) row[6]).intValue();
                managementChain.add(mapNode(row, rawDepth - 1));
            }
        }

        List<Object[]> subtreeRows = employeeRepository.findSubtreeReportsRaw(employeeId);
        List<EmployeeHierarchyResponse.HierarchyNode> subtreeReports = new ArrayList<>(subtreeRows.size());
        List<EmployeeHierarchyResponse.HierarchyNode> directReports = new ArrayList<>();
        for (Object[] row : subtreeRows) {
            int depth = ((Number) row[6]).intValue();
            EmployeeHierarchyResponse.HierarchyNode node = mapNode(row, depth);
            subtreeReports.add(node);
            if (depth == 1) {
                directReports.add(node);
            }
        }

        return new EmployeeHierarchyResponse(
                root.getId(),
                root.getEmployeeCode(),
                root.getFullName(),
                root.getJobTitle(),
                root.getEmploymentStatus(),
                managementChain,
                directReports,
                subtreeReports
        );
    }

    private EmployeeHierarchyResponse.HierarchyNode mapNode(Object[] row, int depth) {
        return new EmployeeHierarchyResponse.HierarchyNode(
                toUuid(row[0]),
                toUuid(row[1]),
                (String) row[2],
                (String) row[3],
                (String) row[4],
                EmploymentStatus.valueOf((String) row[5]),
                depth
        );
    }

    private UUID toUuid(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof UUID uuid) {
            return uuid;
        }
        if (value instanceof byte[] bytes && bytes.length == 16) {
            ByteBuffer bb = ByteBuffer.wrap(bytes);
            return new UUID(bb.getLong(), bb.getLong());
        }
        return UUID.fromString(value.toString());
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
        history.setPreviousValue(previousValue);
        history.setNewValue(newValue);
        history.setReason(reason);
        history.setChangedBy(changedBy);
        history.setChangedAt(clock.instant());
        historyRepository.save(history);
    }

    private void emitUpdatedEvent(EmployeeEntity saved) {
        outboxPort.enqueueEvent(
                saved.getId(),
                MessagingConstants.EVENT_EMPLOYEE_UPDATED,
                MessagingConstants.ROUTING_EMPLOYEE_UPDATED,
                MDC.get(SecurityConstants.MDC_TRACE_ID),
                Map.of(
                        "employeeId", saved.getId(),
                        "authUserId", saved.getAuthUserId(),
                        "employeeCode", saved.getEmployeeCode(),
                        "departmentId", saved.getDepartment() != null ? saved.getDepartment().getId().toString() : "",
                        "designationId", saved.getDesignation() != null ? saved.getDesignation().getId().toString() : "",
                        "managerId", saved.getManagerId() != null ? saved.getManagerId().toString() : "",
                        "employmentStatus", saved.getEmploymentStatus().name(),
                        "occurredAt", clock.instant().toString()
                )
        );
    }
}
