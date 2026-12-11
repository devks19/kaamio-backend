package com.core.main.features.assignment.api.controller;

import com.core.main.features.assignment.api.dto.request.UpsertProviderAvailabilityRequest;
import com.core.main.features.assignment.api.dto.response.ProviderAvailabilityResponse;
import com.core.main.features.assignment.api.dto.response.ProviderDiscoveryResponse;
import com.core.main.features.assignment.application.service.ProviderRegistryService;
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
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/providers")
@RequiredArgsConstructor
@Tag(name = "Provider Discovery & Availability", description = "Spatial/capability-ranked provider discovery and availability/capacity management.")
@SecurityRequirement(name = "bearerAuth")
public class ProviderRegistryController {

    private final ProviderRegistryService registryService;
    private final ResponseFactory responseFactory;

    @GetMapping("/discover")
    @PreAuthorize("@authz.isAuthenticatedUser(authentication) or hasAuthority('INTERNAL_SERVICE')")
    @Operation(summary = "Discover eligible providers", description = "Filters and deterministically ranks providers by service capability, availability, capacity, schedule conflicts, and spatial distance.")
    public ResponseEntity<ApiResponse<List<ProviderDiscoveryResponse>>> discoverProviders(
            @Parameter(description = "Required service offering UUID", required = true) @RequestParam UUID serviceId,
            @Parameter(description = "Service location latitude", example = "12.9716") @RequestParam(required = false) Double latitude,
            @Parameter(description = "Service location longitude", example = "77.5946") @RequestParam(required = false) Double longitude,
            @Parameter(description = "Maximum search radius in km", example = "15.0") @RequestParam(required = false) Double radiusKm,
            @Parameter(description = "Desired schedule window start (UTC ISO-8601)") @RequestParam(required = false) Instant scheduledStartAt,
            @Parameter(description = "Desired schedule window end (UTC ISO-8601)") @RequestParam(required = false) Instant scheduledEndAt,
            @Parameter(description = "Maximum ranked providers returned", example = "20") @RequestParam(defaultValue = "20") int limit,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Eligible providers discovered successfully",
                registryService.discoverProviders(serviceId, latitude, longitude, radiusKm, scheduledStartAt, scheduledEndAt, limit),
                request
        );
    }

    @PutMapping("/{providerId}/availability")
    @PreAuthorize("@authz.hasPermission(authentication, T(com.core.main.shared.constants.SecurityConstants).PERMISSION_PROVIDER_WRITE)")
    @Operation(summary = "Upsert provider availability and service capabilities", description = "Registers or updates provider capacity, location, radius, and capable service UUIDs.")
    public ResponseEntity<ApiResponse<ProviderAvailabilityResponse>> upsertAvailability(
            @Parameter(description = "Provider UUID") @PathVariable UUID providerId,
            @Valid @RequestBody UpsertProviderAvailabilityRequest body,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Provider availability updated successfully",
                registryService.upsertProviderAvailability(providerId, body),
                request
        );
    }

    @GetMapping("/{providerId}/availability")
    @PreAuthorize("@authz.hasPermission(authentication, T(com.core.main.shared.constants.SecurityConstants).PERMISSION_ORDER_READ)")
    @Operation(summary = "Get provider availability", description = "Retrieves current availability flags, capacity, location, and certified services for a provider.")
    public ResponseEntity<ApiResponse<ProviderAvailabilityResponse>> getAvailability(
            @Parameter(description = "Provider UUID") @PathVariable UUID providerId,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Provider availability retrieved successfully",
                registryService.getProviderAvailability(providerId),
                request
        );
    }
}
