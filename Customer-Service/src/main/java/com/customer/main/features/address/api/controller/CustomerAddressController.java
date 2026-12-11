package com.customer.main.features.address.api.controller;

import com.customer.main.features.address.api.dto.request.CreateCustomerAddressRequest;
import com.customer.main.features.address.api.dto.request.PatchCustomerAddressRequest;
import com.customer.main.features.address.api.dto.request.UpdateCustomerAddressRequest;
import com.customer.main.features.address.api.dto.response.CustomerAddressResponse;
import com.customer.main.features.address.api.dto.response.NearbyAddressResponse;
import com.customer.main.features.address.application.service.CustomerAddressService;
import com.customer.main.features.address.domain.enums.AddressType;
import com.customer.main.features.customer.application.service.CustomerService;
import com.customer.main.features.customer.infrastructure.persistence.entity.CustomerEntity;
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
@Tag(name = "Customer Addresses & Geolocation", description = "Customer address book CRUD, default address designation, caller address endpoints, and PostGIS proximity search.")
@SecurityRequirement(name = "bearerAuth")
public class CustomerAddressController {

    private final CustomerAddressService addressService;
    private final CustomerService customerService;
    private final ResponseFactory responseFactory;

    @PostMapping("/{customerId}/addresses")
    @PreAuthorize("@authz.canAccessCustomer(authentication, #customerId, T(com.customer.main.shared.constants.SecurityConstants).PERMISSION_CUSTOMER_ADDRESS_WRITE)")
    @Operation(summary = "Add address to customer", description = "Creates a new service/billing address for the specified customer.")
    public ResponseEntity<ApiResponse<CustomerAddressResponse>> addAddress(
            @Parameter(description = "Customer UUID") @PathVariable UUID customerId,
            @AuthenticationPrincipal AuthenticatedUser principal,
            @Valid @RequestBody CreateCustomerAddressRequest body,
            HttpServletRequest request
    ) {
        UUID actorId = principal != null ? principal.userId() : null;
        return responseFactory.created(
                "Customer address added successfully",
                addressService.addAddress(customerId, body, actorId),
                request
        );
    }

    @GetMapping("/{customerId}/addresses")
    @PreAuthorize("@authz.canAccessCustomer(authentication, #customerId, T(com.customer.main.shared.constants.SecurityConstants).PERMISSION_CUSTOMER_ADDRESS_READ)")
    @Operation(summary = "List customer addresses", description = "Lists addresses for a customer with optional inactive, address type, and city filters.")
    public ResponseEntity<ApiResponse<List<CustomerAddressResponse>>> listAddresses(
            @Parameter(description = "Customer UUID") @PathVariable UUID customerId,
            @Parameter(description = "Include soft-deleted/inactive addresses", example = "false") @RequestParam(defaultValue = "false") boolean includeInactive,
            @Parameter(description = "Filter by address category") @RequestParam(required = false) AddressType addressType,
            @Parameter(description = "Filter by city name") @RequestParam(required = false) String city,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Customer addresses retrieved successfully",
                addressService.listAddresses(customerId, includeInactive, addressType, city),
                request
        );
    }

    @GetMapping("/{customerId}/addresses/{addressId}")
    @PreAuthorize("@authz.canAccessCustomer(authentication, #customerId, T(com.customer.main.shared.constants.SecurityConstants).PERMISSION_CUSTOMER_ADDRESS_READ)")
    @Operation(summary = "Get customer address by ID", description = "Retrieves a specific address belonging to the customer.")
    public ResponseEntity<ApiResponse<CustomerAddressResponse>> getAddress(
            @Parameter(description = "Customer UUID") @PathVariable UUID customerId,
            @Parameter(description = "Address UUID") @PathVariable UUID addressId,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Customer address retrieved successfully",
                addressService.getAddress(customerId, addressId),
                request
        );
    }

    @PutMapping("/{customerId}/addresses/{addressId}")
    @PreAuthorize("@authz.canAccessCustomer(authentication, #customerId, T(com.customer.main.shared.constants.SecurityConstants).PERMISSION_CUSTOMER_ADDRESS_WRITE)")
    @Operation(summary = "Replace customer address", description = "Full replacement of an existing customer address.")
    public ResponseEntity<ApiResponse<CustomerAddressResponse>> updateAddress(
            @Parameter(description = "Customer UUID") @PathVariable UUID customerId,
            @Parameter(description = "Address UUID") @PathVariable UUID addressId,
            @AuthenticationPrincipal AuthenticatedUser principal,
            @Valid @RequestBody UpdateCustomerAddressRequest body,
            HttpServletRequest request
    ) {
        UUID actorId = principal != null ? principal.userId() : null;
        return responseFactory.ok(
                "Customer address updated successfully",
                addressService.updateAddress(customerId, addressId, body, actorId),
                request
        );
    }

    @PatchMapping("/{customerId}/addresses/{addressId}")
    @PreAuthorize("@authz.canAccessCustomer(authentication, #customerId, T(com.customer.main.shared.constants.SecurityConstants).PERMISSION_CUSTOMER_ADDRESS_WRITE)")
    @Operation(summary = "Partially update customer address", description = "Applies non-null updates to an address record.")
    public ResponseEntity<ApiResponse<CustomerAddressResponse>> patchAddress(
            @Parameter(description = "Customer UUID") @PathVariable UUID customerId,
            @Parameter(description = "Address UUID") @PathVariable UUID addressId,
            @AuthenticationPrincipal AuthenticatedUser principal,
            @Valid @RequestBody PatchCustomerAddressRequest body,
            HttpServletRequest request
    ) {
        UUID actorId = principal != null ? principal.userId() : null;
        return responseFactory.ok(
                "Customer address updated successfully",
                addressService.patchAddress(customerId, addressId, body, actorId),
                request
        );
    }

    @DeleteMapping("/{customerId}/addresses/{addressId}")
    @PreAuthorize("@authz.canAccessCustomer(authentication, #customerId, T(com.customer.main.shared.constants.SecurityConstants).PERMISSION_CUSTOMER_ADDRESS_WRITE)")
    @Operation(summary = "Delete customer address", description = "Removes/deactivates the address (re-assigning default if applicable) and returns HTTP 204.")
    public ResponseEntity<Void> deleteAddress(
            @Parameter(description = "Customer UUID") @PathVariable UUID customerId,
            @Parameter(description = "Address UUID") @PathVariable UUID addressId,
            @AuthenticationPrincipal AuthenticatedUser principal
    ) {
        UUID actorId = principal != null ? principal.userId() : null;
        addressService.deleteAddress(customerId, addressId, actorId);
        return responseFactory.noContent();
    }

    @PatchMapping("/{customerId}/addresses/{addressId}/default")
    @PreAuthorize("@authz.canAccessCustomer(authentication, #customerId, T(com.customer.main.shared.constants.SecurityConstants).PERMISSION_CUSTOMER_ADDRESS_WRITE)")
    @Operation(summary = "Set default customer address", description = "Atomically promotes the given address as the customer's sole default address.")
    public ResponseEntity<ApiResponse<CustomerAddressResponse>> setDefaultAddress(
            @Parameter(description = "Customer UUID") @PathVariable UUID customerId,
            @Parameter(description = "Address UUID") @PathVariable UUID addressId,
            @AuthenticationPrincipal AuthenticatedUser principal,
            HttpServletRequest request
    ) {
        UUID actorId = principal != null ? principal.userId() : null;
        return responseFactory.ok(
                "Default customer address updated successfully",
                addressService.setDefaultAddress(customerId, addressId, actorId),
                request
        );
    }

    @GetMapping("/me/addresses")
    @PreAuthorize("@authz.isAuthenticatedUser(authentication)")
    @Operation(summary = "List addresses for current authenticated customer", description = "Lists addresses for the caller's owned customer profile.")
    public ResponseEntity<ApiResponse<List<CustomerAddressResponse>>> listMyAddresses(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @Parameter(description = "Optional owned customer UUID") @RequestParam(required = false) UUID customerId,
            @Parameter(description = "Include inactive addresses") @RequestParam(defaultValue = "false") boolean includeInactive,
            @Parameter(description = "Filter by address type") @RequestParam(required = false) AddressType addressType,
            @Parameter(description = "Filter by city") @RequestParam(required = false) String city,
            HttpServletRequest request
    ) {
        CustomerEntity customer = customerService.resolveCustomerEntityForOwner(principal.userId(), customerId);
        return responseFactory.ok(
                "Customer addresses retrieved successfully",
                addressService.listAddresses(customer.getId(), includeInactive, addressType, city),
                request
        );
    }

    @PostMapping("/me/addresses")
    @PreAuthorize("@authz.isAuthenticatedUser(authentication)")
    @Operation(summary = "Add address for current authenticated customer", description = "Creates a new address under the caller's owned customer profile.")
    public ResponseEntity<ApiResponse<CustomerAddressResponse>> addMyAddress(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @Parameter(description = "Optional owned customer UUID") @RequestParam(required = false) UUID customerId,
            @Valid @RequestBody CreateCustomerAddressRequest body,
            HttpServletRequest request
    ) {
        CustomerEntity customer = customerService.resolveCustomerEntityForOwner(principal.userId(), customerId);
        return responseFactory.created(
                "Customer address added successfully",
                addressService.addAddress(customer.getId(), body, principal.userId()),
                request
        );
    }

    @GetMapping("/addresses/nearby")
    @PreAuthorize("@authz.hasPermission(authentication, T(com.customer.main.shared.constants.SecurityConstants).PERMISSION_CUSTOMER_ADDRESS_READ)")
    @Operation(summary = "Search nearby customer addresses (paginated)", description = "PostGIS spatial radius search ordered by distance from `(latitude, longitude)`.")
    public ResponseEntity<ApiResponse<List<NearbyAddressResponse>>> findNearbyAddresses(
            @Parameter(description = "Reference latitude (-90 to 90)", example = "12.9716", required = true) @RequestParam double latitude,
            @Parameter(description = "Reference longitude (-180 to 180)", example = "77.5946", required = true) @RequestParam double longitude,
            @Parameter(description = "Search radius in kilometers", example = "10.0") @RequestParam(defaultValue = "10.0") double radiusKm,
            @ParameterObject Pageable pageable,
            HttpServletRequest request
    ) {
        Page<NearbyAddressResponse> page = addressService.findNearbyAddresses(latitude, longitude, radiusKm, pageable);
        return responseFactory.paged("Nearby customer addresses retrieved successfully", page, request);
    }
}
