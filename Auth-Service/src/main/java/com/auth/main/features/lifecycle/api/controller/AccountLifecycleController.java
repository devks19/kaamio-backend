package com.auth.main.features.lifecycle.api.controller;

import com.auth.main.features.lifecycle.api.dto.request.AccountStatusChangeRequest;
import com.auth.main.features.lifecycle.api.dto.response.AccountStatusResponse;
import com.auth.main.features.lifecycle.application.service.AccountLifecycleService;
import com.auth.main.infrastructure.security.AuthenticatedUser;
import com.auth.main.shared.response.ApiResponse;
import com.auth.main.shared.response.ResponseFactory;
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
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/accounts")
@RequiredArgsConstructor
@Tag(name = "Account Lifecycle", description = "Administrative and self-service account status inspection, activation, suspension, and deactivation.")
@SecurityRequirement(name = "bearerAuth")
public class AccountLifecycleController {

    private final AccountLifecycleService accountLifecycleService;
    private final ResponseFactory responseFactory;

    @GetMapping("/{userId}")
    @PreAuthorize("@authz.canAccessUser(authentication, #userId, 'auth:account:read')")
    @Operation(summary = "Get account lifecycle status", description = "Retrieves account status, email verification state, lockout timestamp, and audit timestamps.")
    public ResponseEntity<ApiResponse<AccountStatusResponse>> getAccountStatus(
            @Parameter(description = "Target user UUID", example = "550e8400-e29b-41d4-a716-446655440000") @PathVariable UUID userId,
            HttpServletRequest httpRequest
    ) {
        AccountStatusResponse response = accountLifecycleService.getAccountStatus(userId);
        return responseFactory.ok("Account status retrieved successfully", response, httpRequest);
    }

    @PostMapping("/{userId}/activate")
    @PreAuthorize("@authz.hasPermission(authentication, 'auth:account:activate')")
    @Operation(summary = "Activate an account", description = "Transitions the target account to ACTIVE status and emits AccountStatusChanged outbox event.")
    public ResponseEntity<ApiResponse<AccountStatusResponse>> activateAccount(
            @Parameter(description = "Target user UUID") @PathVariable UUID userId,
            @Valid @RequestBody(required = false) AccountStatusChangeRequest request,
            @AuthenticationPrincipal AuthenticatedUser actor,
            HttpServletRequest httpRequest
    ) {
        AccountStatusResponse response = accountLifecycleService.activateAccount(userId, request, actor);
        return responseFactory.ok("Account activated successfully", response, httpRequest);
    }

    @PostMapping("/{userId}/suspend")
    @PreAuthorize("@authz.hasPermission(authentication, 'auth:account:suspend')")
    @Operation(summary = "Suspend an account", description = "Transitions the target account to SUSPENDED status and revokes active tokens.")
    public ResponseEntity<ApiResponse<AccountStatusResponse>> suspendAccount(
            @Parameter(description = "Target user UUID") @PathVariable UUID userId,
            @Valid @RequestBody(required = false) AccountStatusChangeRequest request,
            @AuthenticationPrincipal AuthenticatedUser actor,
            HttpServletRequest httpRequest
    ) {
        AccountStatusResponse response = accountLifecycleService.suspendAccount(userId, request, actor);
        return responseFactory.ok("Account suspended successfully", response, httpRequest);
    }

    @PostMapping("/{userId}/deactivate")
    @PreAuthorize("@authz.canSelfOrHasPermission(authentication, #userId, 'auth:account:deactivate')")
    @Operation(summary = "Deactivate an account", description = "Deactivates an account (allowed for account owner or administrator with `auth:account:deactivate`) and revokes tokens.")
    public ResponseEntity<ApiResponse<AccountStatusResponse>> deactivateAccount(
            @Parameter(description = "Target user UUID") @PathVariable UUID userId,
            @Valid @RequestBody(required = false) AccountStatusChangeRequest request,
            @AuthenticationPrincipal AuthenticatedUser actor,
            HttpServletRequest httpRequest
    ) {
        AccountStatusResponse response = accountLifecycleService.deactivateAccount(userId, request, actor);
        return responseFactory.ok("Account deactivated successfully", response, httpRequest);
    }
}
