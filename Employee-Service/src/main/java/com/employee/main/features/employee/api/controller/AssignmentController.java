package com.employee.main.features.employee.api.controller;

import com.employee.main.features.employee.api.dto.request.AssignDepartmentRequest;
import com.employee.main.features.employee.api.dto.request.AssignDesignationRequest;
import com.employee.main.features.employee.api.dto.request.AssignManagerRequest;
import com.employee.main.features.employee.api.dto.response.EmployeeHierarchyResponse;
import com.employee.main.features.employee.api.dto.response.EmployeeResponse;
import com.employee.main.features.employee.application.service.OrganizationalAssignmentService;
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
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/employees/{employeeId}")
@RequiredArgsConstructor
@Tag(name = "Employee Assignments & Hierarchy", description = "Department, designation, reporting manager assignment, and organizational hierarchy traversal.")
@SecurityRequirement(name = "bearerAuth")
public class AssignmentController {

    private final OrganizationalAssignmentService assignmentService;
    private final ResponseFactory responseFactory;

    @PutMapping("/department")
    @PreAuthorize("@authz.hasPermission(authentication, T(com.employee.main.shared.constants.SecurityConstants).PERMISSION_EMPLOYEE_WRITE)")
    @Operation(summary = "Assign department", description = "Reassigns an employee to an active department.")
    public ResponseEntity<ApiResponse<EmployeeResponse>> assignDepartment(
            @Parameter(description = "Employee UUID") @PathVariable UUID employeeId,
            @AuthenticationPrincipal AuthenticatedUser principal,
            @Valid @RequestBody AssignDepartmentRequest body,
            HttpServletRequest request
    ) {
        UUID actorId = principal != null ? principal.userId() : null;
        return responseFactory.ok(
                "Department assigned successfully",
                assignmentService.assignDepartment(employeeId, body, actorId),
                request
        );
    }

    @PutMapping("/designation")
    @PreAuthorize("@authz.hasPermission(authentication, T(com.employee.main.shared.constants.SecurityConstants).PERMISSION_EMPLOYEE_WRITE)")
    @Operation(summary = "Assign designation", description = "Reassigns an employee to an active job designation.")
    public ResponseEntity<ApiResponse<EmployeeResponse>> assignDesignation(
            @Parameter(description = "Employee UUID") @PathVariable UUID employeeId,
            @AuthenticationPrincipal AuthenticatedUser principal,
            @Valid @RequestBody AssignDesignationRequest body,
            HttpServletRequest request
    ) {
        UUID actorId = principal != null ? principal.userId() : null;
        return responseFactory.ok(
                "Designation assigned successfully",
                assignmentService.assignDesignation(employeeId, body, actorId),
                request
        );
    }

    @PutMapping("/manager")
    @PreAuthorize("@authz.hasPermission(authentication, T(com.employee.main.shared.constants.SecurityConstants).PERMISSION_EMPLOYEE_WRITE)")
    @Operation(summary = "Assign reporting manager", description = "Sets or clears an employee's reporting manager with self/circular reporting cycle prevention.")
    public ResponseEntity<ApiResponse<EmployeeResponse>> assignManager(
            @Parameter(description = "Employee UUID") @PathVariable UUID employeeId,
            @AuthenticationPrincipal AuthenticatedUser principal,
            @Valid @RequestBody AssignManagerRequest body,
            HttpServletRequest request
    ) {
        UUID actorId = principal != null ? principal.userId() : null;
        return responseFactory.ok(
                "Reporting manager assigned successfully",
                assignmentService.assignManager(employeeId, body, actorId),
                request
        );
    }

    @GetMapping("/hierarchy")
    @PreAuthorize("@authz.canAccessEmployee(authentication, #employeeId, T(com.employee.main.shared.constants.SecurityConstants).PERMISSION_EMPLOYEE_READ)")
    @Operation(summary = "Get reporting hierarchy", description = "Returns upward management chain, direct reports, and recursive subtree via PostgreSQL CTE.")
    public ResponseEntity<ApiResponse<EmployeeHierarchyResponse>> getHierarchy(
            @Parameter(description = "Employee UUID") @PathVariable UUID employeeId,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Employee reporting hierarchy retrieved successfully",
                assignmentService.getHierarchy(employeeId),
                request
        );
    }
}
