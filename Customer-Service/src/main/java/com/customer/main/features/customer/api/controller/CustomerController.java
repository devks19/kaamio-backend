package com.customer.main.features.customer.api.controller;

import com.customer.main.features.customer.api.dto.request.CreateCustomerRequest;
import com.customer.main.features.customer.api.dto.request.LinkCustomerAccountRequest;
import com.customer.main.features.customer.api.dto.request.PatchCustomerRequest;
import com.customer.main.features.customer.api.dto.request.UpdateCustomerRequest;
import com.customer.main.features.customer.api.dto.request.UpdateCustomerStatusRequest;
import com.customer.main.features.customer.api.dto.response.CustomerResponse;
import com.customer.main.features.customer.api.dto.response.CustomerStatusHistoryResponse;
import com.customer.main.features.customer.api.dto.response.CustomerSummaryResponse;
import com.customer.main.features.customer.application.service.CustomerService;
import com.customer.main.features.customer.domain.enums.CustomerStatus;
import com.customer.main.features.customer.domain.enums.CustomerType;
import com.customer.main.infrastructure.security.AuthenticatedUser;
import com.customer.main.shared.response.ApiResponse;
import com.customer.main.shared.response.ResponseFactory;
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
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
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
@RequestMapping("/api/v1/customers")
@RequiredArgsConstructor
@Tag(name = "Customers", description = "Customer registration/onboarding, guest and linked profiles, account linking, status lifecycle, and audit history.")
@SecurityRequirement(name = "bearerAuth")
public class CustomerController {

    private final CustomerService customerService;
    private final ResponseFactory responseFactory;

    @PostMapping
    @PreAuthorize("@authz.canCreateCustomer(authentication, #body.authUserId(), #body.customerType() == T(com.customer.main.features.customer.domain.enums.CustomerType).GUEST)")
    @Operation(summary = "Create customer record", description = "Creates a linked or guest customer with concurrency-safe customer code generation.")
    public ResponseEntity<ApiResponse<CustomerResponse>> createCustomer(
            Authentication authentication,
            @Valid @RequestBody CreateCustomerRequest body,
            HttpServletRequest request
    ) {
        return responseFactory.created(
                "Customer created successfully",
                customerService.createCustomer(body, authentication),
                request
        );
    }

    @GetMapping
    @PreAuthorize("@authz.hasPermission(authentication, T(com.customer.main.shared.constants.SecurityConstants).PERMISSION_CUSTOMER_READ)")
    @Operation(summary = "Search customers (paginated)", description = "Filters customer records by lifecycle status, customer type, account linkage, and search text.")
    public ResponseEntity<ApiResponse<List<CustomerSummaryResponse>>> searchCustomers(
            @Parameter(description = "Filter by business status") @RequestParam(required = false) CustomerStatus status,
            @Parameter(description = "Filter by customer type") @RequestParam(required = false) CustomerType customerType,
            @Parameter(description = "Filter by Auth linkage flag") @RequestParam(required = false) Boolean linked,
            @Parameter(description = "Case-insensitive search by code, name, email, or phone") @RequestParam(required = false) String search,
            @ParameterObject Pageable pageable,
            HttpServletRequest request
    ) {
        Page<CustomerSummaryResponse> page = customerService.searchCustomers(status, customerType, linked, search, pageable);
        return responseFactory.paged("Customers retrieved successfully", page, request);
    }

    @GetMapping("/me")
    @PreAuthorize("@authz.isAuthenticatedUser(authentication)")
    @Operation(summary = "Get current caller's customer profile", description = "Resolves the primary (or explicitly specified owned) customer record for the caller's Auth user ID.")
    public ResponseEntity<ApiResponse<CustomerResponse>> getMyCustomer(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @Parameter(description = "Optional customer UUID when account links multiple profiles") @RequestParam(required = false) UUID customerId,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Customer profile retrieved successfully",
                customerService.getMyCustomer(principal.userId(), customerId),
                request
        );
    }

    @GetMapping("/me/profiles")
    @PreAuthorize("@authz.isAuthenticatedUser(authentication)")
    @Operation(summary = "List linked customer profiles for current user", description = "Returns all customer profiles associated with the authenticated user's Auth ID.")
    public ResponseEntity<ApiResponse<List<CustomerResponse>>> listMyProfiles(
            @AuthenticationPrincipal AuthenticatedUser principal,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Linked customer profiles retrieved successfully",
                customerService.listMyCustomerProfiles(principal.userId()),
                request
        );
    }

    @GetMapping("/{customerId}")
    @PreAuthorize("@authz.canAccessCustomer(authentication, #customerId, T(com.customer.main.shared.constants.SecurityConstants).PERMISSION_CUSTOMER_READ)")
    @Operation(summary = "Get customer by UUID", description = "Retrieves full customer details for owner or authorized administrator.")
    public ResponseEntity<ApiResponse<CustomerResponse>> getCustomerById(
            @Parameter(description = "Customer UUID") @PathVariable UUID customerId,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Customer retrieved successfully",
                customerService.getCustomerById(customerId),
                request
        );
    }

    @GetMapping("/{customerId}/summary")
    @PreAuthorize("@authz.canAccessCustomer(authentication, #customerId, T(com.customer.main.shared.constants.SecurityConstants).PERMISSION_CUSTOMER_READ)")
    @Operation(summary = "Get customer summary by UUID", description = "Retrieves compact customer summary details.")
    public ResponseEntity<ApiResponse<CustomerSummaryResponse>> getCustomerSummary(
            @Parameter(description = "Customer UUID") @PathVariable UUID customerId,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Customer summary retrieved successfully",
                customerService.getCustomerSummary(customerId),
                request
        );
    }

    @GetMapping("/code/{customerCode}")
    @PreAuthorize("@authz.hasPermission(authentication, T(com.customer.main.shared.constants.SecurityConstants).PERMISSION_CUSTOMER_READ)")
    @Operation(summary = "Get customer by code", description = "Looks up a customer record using its generated customer code (e.g. `CUS-2026-0001`).")
    public ResponseEntity<ApiResponse<CustomerResponse>> getCustomerByCode(
            @Parameter(description = "Unique customer business code", example = "CUS-2026-0001") @PathVariable String customerCode,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Customer retrieved successfully",
                customerService.getCustomerByCode(customerCode),
                request
        );
    }

    @PutMapping("/{customerId}")
    @PreAuthorize("@authz.canAccessCustomer(authentication, #customerId, T(com.customer.main.shared.constants.SecurityConstants).PERMISSION_CUSTOMER_WRITE)")
    @Operation(summary = "Replace customer details", description = "Full replacement update for customer details with optimistic locking support.")
    public ResponseEntity<ApiResponse<CustomerResponse>> updateCustomer(
            @Parameter(description = "Customer UUID") @PathVariable UUID customerId,
            @AuthenticationPrincipal AuthenticatedUser principal,
            @Valid @RequestBody UpdateCustomerRequest body,
            HttpServletRequest request
    ) {
        UUID actorId = principal != null ? principal.userId() : null;
        return responseFactory.ok(
                "Customer updated successfully",
                customerService.updateCustomer(customerId, body, actorId),
                request
        );
    }

    @PatchMapping("/{customerId}")
    @PreAuthorize("@authz.canAccessCustomer(authentication, #customerId, T(com.customer.main.shared.constants.SecurityConstants).PERMISSION_CUSTOMER_WRITE)")
    @Operation(summary = "Partially update customer details", description = "Applies non-null field updates with optimistic locking support.")
    public ResponseEntity<ApiResponse<CustomerResponse>> patchCustomer(
            @Parameter(description = "Customer UUID") @PathVariable UUID customerId,
            @AuthenticationPrincipal AuthenticatedUser principal,
            @Valid @RequestBody PatchCustomerRequest body,
            HttpServletRequest request
    ) {
        UUID actorId = principal != null ? principal.userId() : null;
        return responseFactory.ok(
                "Customer updated successfully",
                customerService.patchCustomer(customerId, body, actorId),
                request
        );
    }

    @PatchMapping("/{customerId}/status")
    @PreAuthorize("@authz.hasPermission(authentication, T(com.customer.main.shared.constants.SecurityConstants).PERMISSION_CUSTOMER_STATUS_WRITE)")
    @Operation(summary = "Update customer lifecycle status", description = "Transitions customer status (ACTIVE, SUSPENDED, DEACTIVATED, etc.) and records status history.")
    public ResponseEntity<ApiResponse<CustomerResponse>> updateStatus(
            @Parameter(description = "Customer UUID") @PathVariable UUID customerId,
            @AuthenticationPrincipal AuthenticatedUser principal,
            @Valid @RequestBody UpdateCustomerStatusRequest body,
            HttpServletRequest request
    ) {
        UUID actorId = principal != null ? principal.userId() : null;
        return responseFactory.ok(
                "Customer status updated successfully",
                customerService.updateCustomerStatus(customerId, body, actorId),
                request
        );
    }

    @PostMapping("/{customerId}/link-account")
    @PreAuthorize("@authz.hasPermission(authentication, T(com.customer.main.shared.constants.SecurityConstants).PERMISSION_CUSTOMER_LINK_WRITE)")
    @Operation(summary = "Link customer to Auth account", description = "Binds an existing customer record to an Auth Service user UUID and emits an outbox event.")
    public ResponseEntity<ApiResponse<CustomerResponse>> linkAccount(
            @Parameter(description = "Customer UUID") @PathVariable UUID customerId,
            @AuthenticationPrincipal AuthenticatedUser principal,
            @Valid @RequestBody LinkCustomerAccountRequest body,
            HttpServletRequest request
    ) {
        UUID actorId = principal != null ? principal.userId() : null;
        return responseFactory.ok(
                "Customer account linked successfully",
                customerService.linkAccount(customerId, body, actorId),
                request
        );
    }

    @DeleteMapping("/{customerId}/link-account")
    @PreAuthorize("@authz.hasPermission(authentication, T(com.customer.main.shared.constants.SecurityConstants).PERMISSION_CUSTOMER_LINK_WRITE)")
    @Operation(summary = "Unlink Auth account from customer", description = "Detaches the bound Auth user UUID while preserving the customer business record and returns the updated record.")
    public ResponseEntity<ApiResponse<CustomerResponse>> unlinkAccount(
            @Parameter(description = "Customer UUID") @PathVariable UUID customerId,
            @AuthenticationPrincipal AuthenticatedUser principal,
            HttpServletRequest request
    ) {
        UUID actorId = principal != null ? principal.userId() : null;
        return responseFactory.ok(
                "Customer account unlinked successfully",
                customerService.unlinkAccount(customerId, actorId),
                request
        );
    }

    @GetMapping("/{customerId}/history")
    @PreAuthorize("@authz.canAccessCustomer(authentication, #customerId, T(com.customer.main.shared.constants.SecurityConstants).PERMISSION_CUSTOMER_READ)")
    @Operation(summary = "Get customer status history (paginated)", description = "Retrieves chronological lifecycle and ownership change audit entries.")
    public ResponseEntity<ApiResponse<List<CustomerStatusHistoryResponse>>> getHistory(
            @Parameter(description = "Customer UUID") @PathVariable UUID customerId,
            @ParameterObject Pageable pageable,
            HttpServletRequest request
    ) {
        return responseFactory.paged(
                "Customer history retrieved successfully",
                customerService.getCustomerHistory(customerId, pageable),
                request
        );
    }
}
