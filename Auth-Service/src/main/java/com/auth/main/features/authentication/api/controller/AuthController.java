package com.auth.main.features.authentication.api.controller;

import com.auth.main.features.authentication.api.dto.request.ChangePasswordRequest;
import com.auth.main.features.authentication.api.dto.request.LoginRequest;
import com.auth.main.features.authentication.api.dto.request.LogoutRequest;
import com.auth.main.features.authentication.api.dto.request.RefreshTokenRequest;
import com.auth.main.features.authentication.api.dto.request.RegisterRequest;
import com.auth.main.features.authentication.api.dto.response.AuthTokenResponse;
import com.auth.main.features.authentication.api.dto.response.RegisterResponse;
import com.auth.main.features.authentication.api.dto.response.UserSummaryResponse;
import com.auth.main.features.authentication.application.service.AuthenticationApplicationService;
import com.auth.main.infrastructure.security.AuthenticatedUser;
import com.auth.main.shared.response.ApiResponse;
import com.auth.main.shared.response.ResponseFactory;
import com.auth.main.shared.utility.RequestUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
@Tag(name = "Authentication & Sessions", description = "Account registration, login, JWT rotation, logout, password changes, and current session inspection.")
public class AuthController {

    private final AuthenticationApplicationService authService;
    private final ResponseFactory responseFactory;

    @PostMapping("/register")
    @Operation(summary = "Register a new account", description = "Creates an account with PENDING_VERIFICATION status, assigns default roles, and dispatches an email verification event.", security = {})
    public ResponseEntity<ApiResponse<RegisterResponse>> register(
            @Valid @RequestBody RegisterRequest request,
            HttpServletRequest httpRequest
    ) {
        RegisterResponse result = authService.register(request, RequestUtils.extractClientIp(httpRequest));
        return responseFactory.created("Account registered successfully", result, httpRequest);
    }

    @PostMapping("/login")
    @Operation(summary = "Authenticate with email and password", description = "Validates credentials, checks account verification/activation/lockout status, and issues an access JWT and rotating refresh token.", security = {})
    public ResponseEntity<ApiResponse<AuthTokenResponse>> login(
            @Valid @RequestBody LoginRequest request,
            HttpServletRequest httpRequest
    ) {
        AuthTokenResponse result = authService.login(
                request,
                RequestUtils.extractClientIp(httpRequest),
                httpRequest.getHeader("User-Agent")
        );
        return responseFactory.ok("Authenticated successfully", result, httpRequest);
    }

    @PostMapping("/refresh")
    @Operation(summary = "Rotate refresh token", description = "Exchanges a valid refresh token for a new access JWT and new refresh token with reuse-detection protection.", security = {})
    public ResponseEntity<ApiResponse<AuthTokenResponse>> refresh(
            @Valid @RequestBody RefreshTokenRequest request,
            HttpServletRequest httpRequest
    ) {
        AuthTokenResponse result = authService.refresh(
                request,
                RequestUtils.extractClientIp(httpRequest),
                httpRequest.getHeader("User-Agent")
        );
        return responseFactory.ok("Token refreshed successfully", result, httpRequest);
    }

    @PostMapping("/logout")
    @PreAuthorize("@authz.isAuthenticatedUser(authentication)")
    @Operation(summary = "Logout current session", description = "Revokes the current access token JTI and optionally the supplied refresh token.")
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<ApiResponse<Void>> logout(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @RequestBody(required = false) LogoutRequest request,
            HttpServletRequest httpRequest
    ) {
        authService.logout(currentUser, request);
        return responseFactory.ok("Logged out successfully", null, httpRequest);
    }

    @PostMapping("/logout-all")
    @PreAuthorize("@authz.isAuthenticatedUser(authentication)")
    @Operation(summary = "Logout all active sessions", description = "Increments token generation and revokes every refresh token held by the authenticated user.")
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<ApiResponse<Void>> logoutAll(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            HttpServletRequest httpRequest
    ) {
        authService.logoutAll(currentUser);
        return responseFactory.ok("All active sessions revoked successfully", null, httpRequest);
    }

    @PostMapping("/password/change")
    @PreAuthorize("@authz.hasPermission(authentication, 'auth:self:manage')")
    @Operation(summary = "Change authenticated user's password", description = "Verifies current password, updates password hash, and revokes active refresh sessions.")
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<ApiResponse<Void>> changePassword(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @Valid @RequestBody ChangePasswordRequest request,
            HttpServletRequest httpRequest
    ) {
        authService.changePassword(currentUser, request);
        return responseFactory.ok("Password updated successfully", null, httpRequest);
    }

    @GetMapping("/me")
    @PreAuthorize("@authz.isAuthenticatedUser(authentication)")
    @Operation(summary = "Get current authenticated user summary", description = "Returns account ID, email, verification/account status, assigned roles, and effective permissions.")
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<ApiResponse<UserSummaryResponse>> me(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            HttpServletRequest httpRequest
    ) {
        UserSummaryResponse summary = authService.getCurrentUserSummary(currentUser);
        return responseFactory.ok("Current user retrieved successfully", summary, httpRequest);
    }
}
