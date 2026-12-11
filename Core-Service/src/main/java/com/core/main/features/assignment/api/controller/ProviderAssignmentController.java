package com.core.main.features.assignment.api.controller;

import com.core.main.features.assignment.api.dto.request.AssignProviderRequest;
import com.core.main.features.assignment.api.dto.request.ProviderAssignmentResponseDecision;
import com.core.main.features.assignment.api.dto.request.ReassignProviderRequest;
import com.core.main.features.assignment.api.dto.response.ProviderAssignmentResponse;
import com.core.main.features.assignment.application.service.ProviderAssignmentService;
import com.core.main.shared.constants.SecurityConstants;
import com.core.main.shared.response.ApiResponse;
import com.core.main.shared.response.ResponseFactory;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/orders/{orderId}")
@RequiredArgsConstructor
@Tag(name = "Provider Assignments", description = "Idempotent provider assignment, reassignment, history tracking, and provider accept/reject responses.")
@SecurityRequirement(name = "bearerAuth")
public class ProviderAssignmentController {

    private final ProviderAssignmentService assignmentService;
    private final ResponseFactory responseFactory;

    @PostMapping("/assign")
    @PreAuthorize("@authz.hasPermission(authentication, T(com.core.main.shared.constants.SecurityConstants).PERMISSION_ORDER_ASSIGN)")
    @Operation(summary = "Assign provider to order", description = "Assigns a specified or top-ranked eligible provider idempotently under row locking.")
    public ResponseEntity<ApiResponse<ProviderAssignmentResponse>> assignOrder(
            @Parameter(description = "Order UUID") @PathVariable UUID orderId,
            @Parameter(description = "Optional idempotency key for assignment retry safety", example = "assign-order-123")
            @RequestHeader(value = SecurityConstants.HEADER_IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @Valid @RequestBody(required = false) AssignProviderRequest body,
            Authentication authentication,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Provider assigned successfully",
                assignmentService.assignOrder(orderId, body, idempotencyKey, authentication),
                request
        );
    }

    @PostMapping("/reassign")
    @PreAuthorize("@authz.hasPermission(authentication, T(com.core.main.shared.constants.SecurityConstants).PERMISSION_ORDER_ASSIGN)")
    @Operation(summary = "Reassign order to another provider", description = "Supersedes active assignment and allocates a replacement eligible provider.")
    public ResponseEntity<ApiResponse<ProviderAssignmentResponse>> reassignOrder(
            @Parameter(description = "Order UUID") @PathVariable UUID orderId,
            @Valid @RequestBody ReassignProviderRequest body,
            Authentication authentication,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Order reassigned successfully",
                assignmentService.reassignOrder(orderId, body, authentication),
                request
        );
    }

    @GetMapping("/assignments")
    @PreAuthorize("@authz.canAccessOrder(authentication, #orderId, T(com.core.main.shared.constants.SecurityConstants).PERMISSION_ORDER_READ)")
    @Operation(summary = "List assignments for order", description = "Retrieves current and historical provider assignments for an order.")
    public ResponseEntity<ApiResponse<List<ProviderAssignmentResponse>>> listAssignments(
            @Parameter(description = "Order UUID") @PathVariable UUID orderId,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Order assignments retrieved successfully",
                assignmentService.listAssignments(orderId),
                request
        );
    }

    @PostMapping("/assignments/{assignmentId}/respond")
    @PreAuthorize("@authz.isAuthenticatedUser(authentication)")
    @Operation(summary = "Respond to assignment offer", description = "Allows the assigned provider to accept or reject a pending assignment.")
    public ResponseEntity<ApiResponse<ProviderAssignmentResponse>> respondToAssignment(
            @Parameter(description = "Order UUID") @PathVariable UUID orderId,
            @Parameter(description = "Assignment UUID") @PathVariable UUID assignmentId,
            @Valid @RequestBody ProviderAssignmentResponseDecision body,
            Authentication authentication,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Assignment response recorded successfully",
                assignmentService.respondToAssignment(orderId, assignmentId, body, authentication),
                request
        );
    }
}
