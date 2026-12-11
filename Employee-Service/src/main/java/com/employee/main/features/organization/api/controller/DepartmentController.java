package com.employee.main.features.organization.api.controller;

import com.employee.main.features.organization.api.dto.request.CreateDepartmentRequest;
import com.employee.main.features.organization.api.dto.request.UpdateDepartmentRequest;
import com.employee.main.features.organization.api.dto.response.DepartmentResponse;
import com.employee.main.features.organization.application.service.DepartmentService;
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
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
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
@RequestMapping("/api/v1/departments")
@RequiredArgsConstructor
@Tag(name = "Departments", description = "Organizational department catalog CRUD operations.")
@SecurityRequirement(name = "bearerAuth")
public class DepartmentController {

    private final DepartmentService departmentService;
    private final ResponseFactory responseFactory;

    @GetMapping
    @PreAuthorize("@authz.hasPermission(authentication, T(com.employee.main.shared.constants.SecurityConstants).PERMISSION_DEPARTMENT_READ)")
    @Operation(summary = "List departments", description = "Lists active or all organizational departments.")
    public ResponseEntity<ApiResponse<List<DepartmentResponse>>> listDepartments(
            @Parameter(description = "Return only active departments", example = "true") @RequestParam(defaultValue = "true") boolean activeOnly,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Departments retrieved successfully",
                departmentService.listDepartments(activeOnly),
                request
        );
    }

    @GetMapping("/{departmentId}")
    @PreAuthorize("@authz.hasPermission(authentication, T(com.employee.main.shared.constants.SecurityConstants).PERMISSION_DEPARTMENT_READ)")
    @Operation(summary = "Get department by UUID", description = "Retrieves a single department definition.")
    public ResponseEntity<ApiResponse<DepartmentResponse>> getDepartment(
            @Parameter(description = "Department UUID") @PathVariable UUID departmentId,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Department retrieved successfully",
                departmentService.getDepartment(departmentId),
                request
        );
    }

    @PostMapping
    @PreAuthorize("@authz.hasPermission(authentication, T(com.employee.main.shared.constants.SecurityConstants).PERMISSION_DEPARTMENT_WRITE)")
    @Operation(summary = "Create department", description = "Creates a new organizational department with a unique code.")
    public ResponseEntity<ApiResponse<DepartmentResponse>> createDepartment(
            @Valid @RequestBody CreateDepartmentRequest body,
            HttpServletRequest request
    ) {
        return responseFactory.created(
                "Department created successfully",
                departmentService.createDepartment(body),
                request
        );
    }

    @PutMapping("/{departmentId}")
    @PreAuthorize("@authz.hasPermission(authentication, T(com.employee.main.shared.constants.SecurityConstants).PERMISSION_DEPARTMENT_WRITE)")
    @Operation(summary = "Update department", description = "Updates department code, name, description, or active flag.")
    public ResponseEntity<ApiResponse<DepartmentResponse>> updateDepartment(
            @Parameter(description = "Department UUID") @PathVariable UUID departmentId,
            @Valid @RequestBody UpdateDepartmentRequest body,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Department updated successfully",
                departmentService.updateDepartment(departmentId, body),
                request
        );
    }

    @DeleteMapping("/{departmentId}")
    @PreAuthorize("@authz.hasPermission(authentication, T(com.employee.main.shared.constants.SecurityConstants).PERMISSION_DEPARTMENT_WRITE)")
    @Operation(summary = "Delete department", description = "Deletes an unused department and returns HTTP 204.")
    public ResponseEntity<Void> deleteDepartment(@Parameter(description = "Department UUID") @PathVariable UUID departmentId) {
        departmentService.deleteDepartment(departmentId);
        return responseFactory.noContent();
    }
}
