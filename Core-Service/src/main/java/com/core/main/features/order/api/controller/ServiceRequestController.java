package com.core.main.features.order.api.controller;

import com.core.main.features.order.api.dto.request.CreateServiceRequestDto;
import com.core.main.features.order.api.dto.request.PatchServiceRequestDto;
import com.core.main.features.order.api.dto.response.ServiceRequestResponse;
import com.core.main.features.order.application.service.ServiceRequestService;
import com.core.main.features.order.domain.enums.RequestStatus;
import com.core.main.shared.response.ApiResponse;
import com.core.main.shared.response.ResponseFactory;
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
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/service-requests")
@RequiredArgsConstructor
@Tag(name = "Service Requests", description = "Creation, editing, listing, and submission of customer service requests prior to booking confirmation.")
@SecurityRequirement(name = "bearerAuth")
public class ServiceRequestController {

    private final ServiceRequestService requestService;
    private final ResponseFactory responseFactory;

    @PostMapping
    @PreAuthorize("@authz.isAuthenticatedUser(authentication) or hasAuthority('INTERNAL_SERVICE')")
    @Operation(summary = "Create service request", description = "Creates a DRAFT service request validated against customer ownership and service availability.")
    public ResponseEntity<ApiResponse<ServiceRequestResponse>> createRequest(
            Authentication authentication,
            @Valid @RequestBody CreateServiceRequestDto body,
            HttpServletRequest request
    ) {
        return responseFactory.created(
                "Service request created successfully",
                requestService.createRequest(body, authentication),
                request
        );
    }

    @GetMapping("/{requestId}")
    @PreAuthorize("@authz.canAccessServiceRequest(authentication, #requestId, T(com.core.main.shared.constants.SecurityConstants).PERMISSION_BOOKING_READ)")
    @Operation(summary = "Get service request by UUID", description = "Retrieves a customer service request.")
    public ResponseEntity<ApiResponse<ServiceRequestResponse>> getRequest(
            @Parameter(description = "Service request UUID") @PathVariable UUID requestId,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Service request retrieved successfully",
                requestService.getRequest(requestId),
                request
        );
    }

    @GetMapping
    @PreAuthorize("@authz.isAuthenticatedUser(authentication) or hasAuthority('INTERNAL_SERVICE')")
    @Operation(summary = "List service requests (paginated)", description = "Lists service requests filtered by customer, status, and service.")
    public ResponseEntity<ApiResponse<List<ServiceRequestResponse>>> listRequests(
            @Parameter(description = "Filter by customer UUID") @RequestParam(required = false) UUID customerId,
            @Parameter(description = "Filter by request lifecycle status") @RequestParam(required = false) RequestStatus status,
            @Parameter(description = "Filter by service offering UUID") @RequestParam(required = false) UUID serviceId,
            @ParameterObject Pageable pageable,
            Authentication authentication,
            HttpServletRequest request
    ) {
        Page<ServiceRequestResponse> page = requestService.listRequests(
                customerId, status, serviceId, pageable, authentication
        );
        return responseFactory.paged("Service requests retrieved successfully", page, request);
    }

    @PatchMapping("/{requestId}")
    @PreAuthorize("@authz.canAccessServiceRequest(authentication, #requestId, T(com.core.main.shared.constants.SecurityConstants).PERMISSION_BOOKING_WRITE)")
    @Operation(summary = "Partially update draft service request", description = "Updates details of a DRAFT service request with optimistic locking check.")
    public ResponseEntity<ApiResponse<ServiceRequestResponse>> patchRequest(
            @Parameter(description = "Service request UUID") @PathVariable UUID requestId,
            @Valid @RequestBody PatchServiceRequestDto body,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Service request updated successfully",
                requestService.patchRequest(requestId, body),
                request
        );
    }

    @PostMapping("/{requestId}/submit")
    @PreAuthorize("@authz.canAccessServiceRequest(authentication, #requestId, T(com.core.main.shared.constants.SecurityConstants).PERMISSION_BOOKING_WRITE)")
    @Operation(summary = "Submit draft service request", description = "Transitions a draft service request to REQUESTED state.")
    public ResponseEntity<ApiResponse<ServiceRequestResponse>> submitRequest(
            @Parameter(description = "Service request UUID") @PathVariable UUID requestId,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Service request submitted successfully",
                requestService.submitRequest(requestId),
                request
        );
    }
}
