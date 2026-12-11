package com.employee.main.features.employee.api.dto.response;

import com.employee.main.features.employee.domain.enums.EmploymentStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;
import java.util.UUID;

@Schema(name = "EmployeeHierarchyResponse", description = "Organizational reporting hierarchy containing upward chain, direct reports, and full subtree")
public record EmployeeHierarchyResponse(
        @Schema(description = "Anchor employee UUID", format = "uuid")
        UUID employeeId,
        @Schema(description = "Anchor employee code", example = "EMP-2026-0001")
        String employeeCode,
        @Schema(description = "Anchor employee full name", example = "Priya Nair")
        String fullName,
        @Schema(description = "Job title", example = "Field Operations Lead")
        String jobTitle,
        @Schema(description = "Employment status", example = "ACTIVE")
        EmploymentStatus employmentStatus,
        @Schema(description = "Upward reporting chain from immediate manager upward")
        List<HierarchyNode> managementChain,
        @Schema(description = "Direct subordinate employees")
        List<HierarchyNode> directReports,
        @Schema(description = "Full recursive reporting subtree below the anchor employee")
        List<HierarchyNode> subtreeReports
) {
    @Schema(name = "HierarchyNode", description = "Single node in the organizational tree")
    public record HierarchyNode(
            @Schema(description = "Employee UUID", format = "uuid")
            UUID employeeId,
            @Schema(description = "Manager employee UUID", format = "uuid", nullable = true)
            UUID managerId,
            @Schema(description = "Employee code", example = "EMP-2026-0002")
            String employeeCode,
            @Schema(description = "Employee full name", example = "Rohan Mehta")
            String fullName,
            @Schema(description = "Job title", nullable = true)
            String jobTitle,
            @Schema(description = "Employment status", example = "ACTIVE")
            EmploymentStatus employmentStatus,
            @Schema(description = "Hierarchy hop distance relative to anchor employee", example = "1")
            int depth
    ) {
    }
}
