package com.employee.main.features.organization.api.controller;

import com.employee.main.features.organization.api.dto.request.CreateDesignationRequest;
import com.employee.main.features.organization.api.dto.request.UpdateDesignationRequest;
import com.employee.main.features.organization.api.dto.response.DesignationResponse;
import com.employee.main.features.organization.application.service.DesignationService;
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
@RequestMapping("/api/v1/designations")
@RequiredArgsConstructor
@Tag(name = "Designations", description = "Job designation and grade-level catalog CRUD operations.")
@SecurityRequirement(name = "bearerAuth")
public class DesignationController {

    private final DesignationService designationService;
    private final ResponseFactory responseFactory;

    @GetMapping
    @PreAuthorize("@authz.hasPermission(authentication, T(com.employee.main.shared.constants.SecurityConstants).PERMISSION_DESIGNATION_READ)")
    @Operation(summary = "List designations", description = "Lists active or all job designations.")
    public ResponseEntity<ApiResponse<List<DesignationResponse>>> listDesignations(
            @Parameter(description = "Return only active designations", example = "true") @RequestParam(defaultValue = "true") boolean activeOnly,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Designations retrieved successfully",
                designationService.listDesignations(activeOnly),
                request
        );
    }

    @GetMapping("/{designationId}")
    @PreAuthorize("@authz.hasPermission(authentication, T(com.employee.main.shared.constants.SecurityConstants).PERMISSION_DESIGNATION_READ)")
    @Operation(summary = "Get designation by UUID", description = "Retrieves a single job designation definition.")
    public ResponseEntity<ApiResponse<DesignationResponse>> getDesignation(
            @Parameter(description = "Designation UUID") @PathVariable UUID designationId,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Designation retrieved successfully",
                designationService.getDesignation(designationId),
                request
        );
    }

    @PostMapping
    @PreAuthorize("@authz.hasPermission(authentication, T(com.employee.main.shared.constants.SecurityConstants).PERMISSION_DESIGNATION_WRITE)")
    @Operation(summary = "Create designation", description = "Creates a new job designation and grade level.")
    public ResponseEntity<ApiResponse<DesignationResponse>> createDesignation(
            @Valid @RequestBody CreateDesignationRequest body,
            HttpServletRequest request
    ) {
        return responseFactory.created(
                "Designation created successfully",
                designationService.createDesignation(body),
                request
        );
    }

    @PutMapping("/{designationId}")
    @PreAuthorize("@authz.hasPermission(authentication, T(com.employee.main.shared.constants.SecurityConstants).PERMISSION_DESIGNATION_WRITE)")
    @Operation(summary = "Update designation", description = "Updates designation metadata or active flag.")
    public ResponseEntity<ApiResponse<DesignationResponse>> updateDesignation(
            @Parameter(description = "Designation UUID") @PathVariable UUID designationId,
            @Valid @RequestBody UpdateDesignationRequest body,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Designation updated successfully",
                designationService.updateDesignation(designationId, body),
                request
        );
    }

    @DeleteMapping("/{designationId}")
    @PreAuthorize("@authz.hasPermission(authentication, T(com.employee.main.shared.constants.SecurityConstants).PERMISSION_DESIGNATION_WRITE)")
    @Operation(summary = "Delete designation", description = "Deletes an unused designation and returns HTTP 204.")
    public ResponseEntity<Void> deleteDesignation(@Parameter(description = "Designation UUID") @PathVariable UUID designationId) {
        designationService.deleteDesignation(designationId);
        return responseFactory.noContent();
    }
}
