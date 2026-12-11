package com.auth.main.features.lifecycle.api.controller;

import com.auth.main.features.lifecycle.api.dto.request.ForgotPasswordRequest;
import com.auth.main.features.lifecycle.api.dto.request.ResendVerificationRequest;
import com.auth.main.features.lifecycle.api.dto.request.ResetPasswordRequest;
import com.auth.main.features.lifecycle.api.dto.request.VerifyEmailRequest;
import com.auth.main.features.lifecycle.api.dto.response.AccountStatusResponse;
import com.auth.main.features.lifecycle.application.service.AccountLifecycleService;
import com.auth.main.shared.response.ApiResponse;
import com.auth.main.shared.response.ResponseFactory;
import com.auth.main.shared.utility.RequestUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
@Tag(name = "Verification & Recovery", description = "Email verification and forgot/reset password public workflows.")
public class VerificationController {

    private final AccountLifecycleService accountLifecycleService;
    private final ResponseFactory responseFactory;

    @PostMapping("/verify-email")
    @Operation(summary = "Verify email address", description = "Validates the single-use verification token and marks the account email as verified/active.", security = {})
    public ResponseEntity<ApiResponse<AccountStatusResponse>> verifyEmail(
            @Valid @RequestBody VerifyEmailRequest request,
            HttpServletRequest httpRequest
    ) {
        AccountStatusResponse response = accountLifecycleService.verifyEmail(
                request,
                RequestUtils.extractClientIp(httpRequest)
        );
        return responseFactory.ok("Email verified successfully", response, httpRequest);
    }

    @PostMapping("/resend-verification")
    @Operation(summary = "Resend verification email", description = "Dispatches a fresh verification token if the account exists and is awaiting email verification.", security = {})
    public ResponseEntity<ApiResponse<Void>> resendVerification(
            @Valid @RequestBody ResendVerificationRequest request,
            HttpServletRequest httpRequest
    ) {
        accountLifecycleService.resendVerification(request, RequestUtils.extractClientIp(httpRequest));
        return responseFactory.ok(
                "If the account requires verification, a verification email has been dispatched",
                null,
                httpRequest
        );
    }

    @PostMapping("/password/forgot")
    @Operation(summary = "Initiate password reset", description = "Dispatches password reset instructions if an eligible account exists for the supplied email.", security = {})
    public ResponseEntity<ApiResponse<Void>> forgotPassword(
            @Valid @RequestBody ForgotPasswordRequest request,
            HttpServletRequest httpRequest
    ) {
        accountLifecycleService.forgotPassword(request, RequestUtils.extractClientIp(httpRequest));
        return responseFactory.ok(
                "If an eligible account exists for this email, password reset instructions have been dispatched",
                null,
                httpRequest
        );
    }

    @PostMapping("/password/reset")
    @Operation(summary = "Complete password reset", description = "Consumes a single-use password reset token, sets the new password, and revokes all active refresh tokens.", security = {})
    public ResponseEntity<ApiResponse<Void>> resetPassword(
            @Valid @RequestBody ResetPasswordRequest request,
            HttpServletRequest httpRequest
    ) {
        accountLifecycleService.resetPassword(request, RequestUtils.extractClientIp(httpRequest));
        return responseFactory.ok("Password reset successfully", null, httpRequest);
    }
}
