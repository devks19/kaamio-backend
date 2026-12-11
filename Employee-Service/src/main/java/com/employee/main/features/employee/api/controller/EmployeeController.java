package com.employee.main.features.employee.api.controller;

import com.employee.main.features.employee.api.dto.request.CreateEmployeeRequest;
import com.employee.main.features.employee.api.dto.request.PatchEmployeeRequest;
import com.employee.main.features.employee.api.dto.request.UpdateEmployeeRequest;
import com.employee.main.features.employee.api.dto.request.UpdateEmploymentStatusRequest;
import com.employee.main.features.employee.api.dto.response.EmployeeResponse;
import com.employee.main.features.employee.api.dto.response.EmployeeSummaryResponse;
import com.employee.main.features.employee.api.dto.response.EmploymentHistoryResponse;
import com.employee.main.features.employee.application.service.EmployeeService;
import com.employee.main.features.employee.domain.enums.EmploymentStatus;
import com.employee.main.features.employee.domain.enums.EmploymentType;
import com.employee.main.infrastructure.security.AuthenticatedUser;
import com.employee.main.shared.response.ApiResponse;
import com.employee.main.shared.response.ResponseFactory;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/employees")
@RequiredArgsConstructor
@Tag(name = "Employees", description = "Employee onboarding, record management, employee code lookup, status transitions, and employment audit history.")
@SecurityRequirement(name = "bearerAuth")
public class EmployeeController {

    private final EmployeeService employeeService;
    private final ResponseFactory responseFactory;

    @PostMapping
    @PreAuthorize("@authz.hasPermission(authentication, T(com.employee.main.shared.constants.SecurityConstants).PERMISSION_EMPLOYEE_WRITE)")
    @Operation(summary = "Create employee record", description = "Creates a new employee with a concurrency-safe database-generated employee code linked to an Auth identity.")
    public ResponseEntity<ApiResponse<EmployeeResponse>> createEmployee(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @Valid @RequestBody CreateEmployeeRequest body,
            HttpServletRequest request
    ) {
        UUID actorId = principal != null ? principal.userId() : null;
        return responseFactory.created(
                "Employee created successfully",
                employeeService.createEmployee(body, actorId),
                request
        );
    }

    @GetMapping
    @PreAuthorize("@authz.hasPermission(authentication, T(com.employee.main.shared.constants.SecurityConstants).PERMISSION_EMPLOYEE_READ)")
    @Operation(summary = "Search employees (paginated)", description = "Filters employees by employment status, department, designation, employment type, and free-text query.")
    public ResponseEntity<ApiResponse<List<EmployeeSummaryResponse>>> searchEmployees(
            @Parameter(description = "Filter by employment status") @RequestParam(required = false) EmploymentStatus status,
            @Parameter(description = "Filter by department UUID") @RequestParam(required = false) UUID departmentId,
            @Parameter(description = "Filter by designation UUID") @RequestParam(required = false) UUID designationId,
            @Parameter(description = "Filter by employment type") @RequestParam(required = false) EmploymentType employmentType,
            @Parameter(description = "Search query across code, name, and email") @RequestParam(required = false) String search,
            @ParameterObject Pageable pageable,
            HttpServletRequest request
    ) {
        Page<EmployeeSummaryResponse> page = employeeService.searchEmployees(
                status, departmentId, designationId, employmentType, search, pageable
        );
        return responseFactory.paged("Employees retrieved successfully", page, request);
    }

    @GetMapping("/me")
    @PreAuthorize("@authz.isAuthenticatedUser(authentication)")
    @Operation(summary = "Get current employee record", description = "Retrieves the employee record mapped to the authenticated caller's Auth user ID.")
    public ResponseEntity<ApiResponse<EmployeeResponse>> getCurrentEmployee(
            @AuthenticationPrincipal AuthenticatedUser principal,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Current employee record retrieved successfully",
                employeeService.getEmployeeByAuthUserId(principal.userId()),
                request
        );
    }

    @GetMapping("/{employeeId}")
    @PreAuthorize("@authz.canAccessEmployee(authentication, #employeeId, T(com.employee.main.shared.constants.SecurityConstants).PERMISSION_EMPLOYEE_READ)")
    @Operation(summary = "Get employee by UUID", description = "Retrieves detailed employee information by employee UUID.")
    public ResponseEntity<ApiResponse<EmployeeResponse>> getEmployeeById(
            @Parameter(description = "Employee UUID") @PathVariable UUID employeeId,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Employee retrieved successfully",
                employeeService.getEmployeeById(employeeId),
                request
        );
    }

    @GetMapping("/{employeeId}/summary")
    @PreAuthorize("@authz.canAccessEmployee(authentication, #employeeId, T(com.employee.main.shared.constants.SecurityConstants).PERMISSION_EMPLOYEE_READ)")
    @Operation(summary = "Get employee summary by UUID", description = "Returns compact employee summary metadata by UUID.")
    public ResponseEntity<ApiResponse<EmployeeSummaryResponse>> getEmployeeSummary(
            @Parameter(description = "Employee UUID") @PathVariable UUID employeeId,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Employee summary retrieved successfully",
                employeeService.getEmployeeSummary(employeeId),
                request
        );
    }

    @GetMapping("/code/{employeeCode}")
    @PreAuthorize("@authz.hasPermission(authentication, T(com.employee.main.shared.constants.SecurityConstants).PERMISSION_EMPLOYEE_READ)")
    @Operation(summary = "Get employee by employee code", description = "Looks up an employee using their unique generated business code (e.g. `EMP-2026-0001`).")
    public ResponseEntity<ApiResponse<EmployeeResponse>> getEmployeeByCode(
            @Parameter(description = "Unique business employee code", example = "EMP-2026-0001") @PathVariable String employeeCode,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Employee retrieved successfully",
                employeeService.getEmployeeByCode(employeeCode),
                request
        );
    }

    @PutMapping("/{employeeId}")
    @PreAuthorize("@authz.hasPermission(authentication, T(com.employee.main.shared.constants.SecurityConstants).PERMISSION_EMPLOYEE_WRITE)")
    @Operation(summary = "Replace employee attributes", description = "Full update of core employee attributes with optimistic locking support.")
    public ResponseEntity<ApiResponse<EmployeeResponse>> updateEmployee(
            @Parameter(description = "Employee UUID") @PathVariable UUID employeeId,
            @AuthenticationPrincipal AuthenticatedUser principal,
            @Valid @RequestBody UpdateEmployeeRequest body,
            HttpServletRequest request
    ) {
        UUID actorId = principal != null ? principal.userId() : null;
        return responseFactory.ok(
                "Employee updated successfully",
                employeeService.updateEmployee(employeeId, body, actorId),
                request
        );
    }

    @PatchMapping("/{employeeId}")
    @PreAuthorize("@authz.hasPermission(authentication, T(com.employee.main.shared.constants.SecurityConstants).PERMISSION_EMPLOYEE_WRITE)")
    @Operation(summary = "Partially update employee attributes", description = "Updates non-null core employee attributes with optimistic locking support.")
    public ResponseEntity<ApiResponse<EmployeeResponse>> patchEmployee(
            @Parameter(description = "Employee UUID") @PathVariable UUID employeeId,
            @AuthenticationPrincipal AuthenticatedUser principal,
            @Valid @RequestBody PatchEmployeeRequest body,
            HttpServletRequest request
    ) {
        UUID actorId = principal != null ? principal.userId() : null;
        return responseFactory.ok(
                "Employee updated successfully",
                employeeService.patchEmployee(employeeId, body, actorId),
                request
        );
    }

    @PatchMapping("/{employeeId}/status")
    @PreAuthorize("@authz.hasPermission(authentication, T(com.employee.main.shared.constants.SecurityConstants).PERMISSION_EMPLOYEE_STATUS_WRITE)")
    @Operation(summary = "Update employment status", description = "Executes a validated employment lifecycle transition and records an audit entry.")
    public ResponseEntity<ApiResponse<EmployeeResponse>> updateEmploymentStatus(
            @Parameter(description = "Employee UUID") @PathVariable UUID employeeId,
            @AuthenticationPrincipal AuthenticatedUser principal,
            @Valid @RequestBody UpdateEmploymentStatusRequest body,
            HttpServletRequest request
    ) {
        UUID actorId = principal != null ? principal.userId() : null;
        return responseFactory.ok(
                "Employment status updated successfully",
                employeeService.updateEmploymentStatus(employeeId, body, actorId),
                request
        );
    }

    @GetMapping("/{employeeId}/history")
    @PreAuthorize("@authz.canAccessEmployee(authentication, #employeeId, T(com.employee.main.shared.constants.SecurityConstants).PERMISSION_EMPLOYEE_READ)")
    @Operation(summary = "Get employment audit history (paginated)", description = "Retrieves chronological organizational and status change audit entries for an employee.")
    public ResponseEntity<ApiResponse<List<EmploymentHistoryResponse>>> getEmploymentHistory(
            @Parameter(description = "Employee UUID") @PathVariable UUID employeeId,
            @ParameterObject Pageable pageable,
            HttpServletRequest request
    ) {
        return responseFactory.paged(
                "Employment history retrieved successfully",
                employeeService.getEmploymentHistory(employeeId, pageable),
                request
        );
    }
}
