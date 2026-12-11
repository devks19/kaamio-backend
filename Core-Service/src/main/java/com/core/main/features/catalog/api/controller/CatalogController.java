package com.core.main.features.catalog.api.controller;

import com.core.main.features.catalog.api.dto.request.CalculatePricingRequest;
import com.core.main.features.catalog.api.dto.request.CreateCategoryRequest;
import com.core.main.features.catalog.api.dto.request.CreateServiceRequest;
import com.core.main.features.catalog.api.dto.request.UpdateCategoryRequest;
import com.core.main.features.catalog.api.dto.request.UpdatePricingRuleRequest;
import com.core.main.features.catalog.api.dto.request.UpdateServiceRequest;
import com.core.main.features.catalog.api.dto.request.UpdateServiceStatusRequest;
import com.core.main.features.catalog.api.dto.response.PricingCalculationResponse;
import com.core.main.features.catalog.api.dto.response.ServiceCategoryResponse;
import com.core.main.features.catalog.api.dto.response.ServiceOfferingResponse;
import com.core.main.features.catalog.api.dto.response.ServicePricingHistoryResponse;
import com.core.main.features.catalog.api.dto.response.ServicePricingResponse;
import com.core.main.features.catalog.api.dto.response.ServiceSummaryResponse;
import com.core.main.features.catalog.application.service.CatalogService;
import com.core.main.features.catalog.application.service.PricingHistoryService;
import com.core.main.features.catalog.domain.enums.PricingModel;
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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
@Tag(name = "Service Catalog & Pricing", description = "Service categories, offerings, availability controls, server-side pricing rules, and immutable pricing preview calculations.")
@SecurityRequirement(name = "bearerAuth")
public class CatalogController {

    private final CatalogService catalogService;
    private final PricingHistoryService pricingHistoryService;
    private final ResponseFactory responseFactory;

    @GetMapping("/service-categories")
    @PreAuthorize("@authz.isAuthenticatedUser(authentication) or hasAuthority('INTERNAL_SERVICE')")
    @Operation(summary = "List service categories", description = "Lists active or all service catalog categories ordered by displayOrder.")
    public ResponseEntity<ApiResponse<List<ServiceCategoryResponse>>> listCategories(
            @Parameter(description = "Return only active categories", example = "true") @RequestParam(defaultValue = "true") boolean activeOnly,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Service categories retrieved successfully",
                catalogService.listCategories(activeOnly),
                request
        );
    }

    @PostMapping("/service-categories")
    @PreAuthorize("@authz.hasPermission(authentication, T(com.core.main.shared.constants.SecurityConstants).PERMISSION_SERVICE_WRITE)")
    @Operation(summary = "Create service category", description = "Creates a service catalog category with unique code.")
    public ResponseEntity<ApiResponse<ServiceCategoryResponse>> createCategory(
            @Valid @RequestBody CreateCategoryRequest body,
            HttpServletRequest request
    ) {
        return responseFactory.created(
                "Service category created successfully",
                catalogService.createCategory(body),
                request
        );
    }

    @PutMapping("/service-categories/{categoryId}")
    @PreAuthorize("@authz.hasPermission(authentication, T(com.core.main.shared.constants.SecurityConstants).PERMISSION_SERVICE_WRITE)")
    @Operation(summary = "Update service category", description = "Updates category details or active status.")
    public ResponseEntity<ApiResponse<ServiceCategoryResponse>> updateCategory(
            @Parameter(description = "Category UUID") @PathVariable UUID categoryId,
            @Valid @RequestBody UpdateCategoryRequest body,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Service category updated successfully",
                catalogService.updateCategory(categoryId, body),
                request
        );
    }

    @PostMapping("/services")
    @PreAuthorize("@authz.hasPermission(authentication, T(com.core.main.shared.constants.SecurityConstants).PERMISSION_SERVICE_WRITE)")
    @Operation(summary = "Create service offering", description = "Creates a service offering with explicit BigDecimal pricing boundaries and initial pricing version.")
    public ResponseEntity<ApiResponse<ServiceOfferingResponse>> createService(
            @Valid @RequestBody CreateServiceRequest body,
            HttpServletRequest request
    ) {
        return responseFactory.created(
                "Service created successfully",
                catalogService.createService(body),
                request
        );
    }

    @GetMapping("/services")
    @PreAuthorize("@authz.isAuthenticatedUser(authentication) or hasAuthority('INTERNAL_SERVICE')")
    @Operation(summary = "Search service offerings (paginated)", description = "Searches service catalog filtered by active/availability status, category, pricing model, and query text.")
    public ResponseEntity<ApiResponse<List<ServiceSummaryResponse>>> searchServices(
            @Parameter(description = "Filter by active flag", example = "true") @RequestParam(defaultValue = "true") boolean activeOnly,
            @Parameter(description = "Filter by booking availability", example = "false") @RequestParam(defaultValue = "false") boolean availableOnly,
            @Parameter(description = "Filter by category UUID") @RequestParam(required = false) UUID categoryId,
            @Parameter(description = "Filter by pricing model") @RequestParam(required = false) PricingModel pricingModel,
            @Parameter(description = "Text search across code and name") @RequestParam(required = false) String search,
            @ParameterObject Pageable pageable,
            HttpServletRequest request
    ) {
        Page<ServiceSummaryResponse> page = catalogService.searchServices(
                activeOnly, availableOnly, categoryId, pricingModel, search, pageable
        );
        return responseFactory.paged("Services retrieved successfully", page, request);
    }

    @GetMapping("/services/{serviceId}")
    @PreAuthorize("@authz.isAuthenticatedUser(authentication) or hasAuthority('INTERNAL_SERVICE')")
    @Operation(summary = "Get service offering details", description = "Retrieves full configuration and pricing boundaries for a service offering.")
    public ResponseEntity<ApiResponse<ServiceOfferingResponse>> getService(
            @Parameter(description = "Service UUID") @PathVariable UUID serviceId,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Service retrieved successfully",
                catalogService.getServiceById(serviceId),
                request
        );
    }

    @PutMapping("/services/{serviceId}")
    @PreAuthorize("@authz.hasPermission(authentication, T(com.core.main.shared.constants.SecurityConstants).PERMISSION_SERVICE_WRITE)")
    @Operation(summary = "Update service offering metadata", description = "Updates descriptive attributes, duration, and quantity limits of a service offering.")
    public ResponseEntity<ApiResponse<ServiceOfferingResponse>> updateService(
            @Parameter(description = "Service UUID") @PathVariable UUID serviceId,
            @Valid @RequestBody UpdateServiceRequest body,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Service updated successfully",
                catalogService.updateService(serviceId, body),
                request
        );
    }

    @PatchMapping("/services/{serviceId}/status")
    @PreAuthorize("@authz.hasPermission(authentication, T(com.core.main.shared.constants.SecurityConstants).PERMISSION_SERVICE_WRITE)")
    @Operation(summary = "Update service active/availability status", description = "Activates, deactivates, or toggles booking availability for a service.")
    public ResponseEntity<ApiResponse<ServiceOfferingResponse>> updateServiceStatus(
            @Parameter(description = "Service UUID") @PathVariable UUID serviceId,
            @Valid @RequestBody UpdateServiceStatusRequest body,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Service status updated successfully",
                catalogService.updateServiceStatus(serviceId, body),
                request
        );
    }

    @GetMapping("/services/{serviceId}/pricing")
    @PreAuthorize("@authz.isAuthenticatedUser(authentication) or hasAuthority('INTERNAL_SERVICE')")
    @Operation(summary = "Get current service pricing rule", description = "Returns active server-side pricing configuration and current pricingVersion.")
    public ResponseEntity<ApiResponse<ServicePricingResponse>> getPricing(
            @Parameter(description = "Service UUID") @PathVariable UUID serviceId,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Service pricing retrieved successfully",
                catalogService.getPricing(serviceId),
                request
        );
    }

    @PutMapping("/services/{serviceId}/pricing")
    @PreAuthorize("@authz.hasPermission(authentication, T(com.core.main.shared.constants.SecurityConstants).PERMISSION_PRICING_WRITE)")
    @Operation(summary = "Update service pricing rule", description = "Increments pricingVersion and records historical pricing version without mutating existing orders.")
    public ResponseEntity<ApiResponse<ServicePricingResponse>> updatePricing(
            @Parameter(description = "Service UUID") @PathVariable UUID serviceId,
            @Valid @RequestBody UpdatePricingRuleRequest body,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Service pricing updated successfully",
                catalogService.updatePricing(serviceId, body),
                request
        );
    }

    @GetMapping("/services/{serviceId}/pricing/history")
    @PreAuthorize("@authz.isAuthenticatedUser(authentication) or hasAuthority('INTERNAL_SERVICE')")
    @Operation(summary = "List pricing rule history (paginated)", description = "Retrieves versioned historical pricing configurations for auditing.")
    public ResponseEntity<ApiResponse<List<ServicePricingHistoryResponse>>> listPricingHistory(
            @Parameter(description = "Service UUID") @PathVariable UUID serviceId,
            @ParameterObject Pageable pageable,
            HttpServletRequest request
    ) {
        return responseFactory.paged(
                "Service pricing history retrieved successfully",
                pricingHistoryService.listPricingHistory(serviceId, pageable),
                request
        );
    }

    @PostMapping("/services/{serviceId}/pricing/calculate")
    @PreAuthorize("@authz.isAuthenticatedUser(authentication) or hasAuthority('INTERNAL_SERVICE')")
    @Operation(summary = "Calculate pricing preview", description = "Computes authoritative server-side itemized subtotal, platform fee, tax, and total, persisting an audit snapshot.")
    public ResponseEntity<ApiResponse<PricingCalculationResponse>> calculatePricingPreview(
            @Parameter(description = "Service UUID") @PathVariable UUID serviceId,
            @Valid @RequestBody(required = false) CalculatePricingRequest body,
            Authentication authentication,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Pricing calculation completed successfully",
                pricingHistoryService.calculateAndRecordPreview(serviceId, body, authentication),
                request
        );
    }

    @GetMapping("/services/{serviceId}/pricing/calculations")
    @PreAuthorize("@authz.hasPermission(authentication, T(com.core.main.shared.constants.SecurityConstants).PERMISSION_PRICING_WRITE)")
    @Operation(summary = "List pricing calculations (paginated)", description = "Retrieves audit trail of server-side pricing preview and order calculations.")
    public ResponseEntity<ApiResponse<List<PricingCalculationResponse>>> listCalculationHistory(
            @Parameter(description = "Service UUID") @PathVariable UUID serviceId,
            @ParameterObject Pageable pageable,
            HttpServletRequest request
    ) {
        return responseFactory.paged(
                "Pricing calculation history retrieved successfully",
                pricingHistoryService.listCalculationHistory(serviceId, pageable),
                request
        );
    }
}
