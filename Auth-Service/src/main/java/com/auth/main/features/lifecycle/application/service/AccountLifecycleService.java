package com.auth.main.features.lifecycle.application.service;

import com.auth.main.features.authentication.domain.enums.AccountStatus;
import com.auth.main.features.authentication.domain.enums.TokenRevocationReason;
import com.auth.main.features.authentication.domain.service.PasswordPolicyValidator;
import com.auth.main.features.authentication.infrastructure.persistence.entity.AuthUserEntity;
import com.auth.main.features.authentication.infrastructure.persistence.repository.JpaAuthUserRepository;
import com.auth.main.features.authentication.infrastructure.persistence.repository.JpaRefreshTokenRepository;
import com.auth.main.features.lifecycle.api.dto.request.AccountStatusChangeRequest;
import com.auth.main.features.lifecycle.api.dto.request.ForgotPasswordRequest;
import com.auth.main.features.lifecycle.api.dto.request.ResendVerificationRequest;
import com.auth.main.features.lifecycle.api.dto.request.ResetPasswordRequest;
import com.auth.main.features.lifecycle.api.dto.request.VerifyEmailRequest;
import com.auth.main.features.lifecycle.api.dto.response.AccountStatusResponse;
import com.auth.main.features.lifecycle.domain.enums.VerificationTokenType;
import com.auth.main.features.rbac.application.service.PermissionEvaluationService;
import com.auth.main.features.rbac.domain.policy.PrivilegeEscalationPolicy;
import com.auth.main.features.rbac.infrastructure.persistence.repository.JpaUserRoleRepository;
import com.auth.main.infrastructure.cache.RateLimiterService;
import com.auth.main.infrastructure.config.AuthProperties;
import com.auth.main.infrastructure.messaging.OutboxService;
import com.auth.main.infrastructure.security.AuthenticatedUser;
import com.auth.main.infrastructure.security.TokenRevocationCacheService;
import com.auth.main.shared.constants.MessagingConstants;
import com.auth.main.shared.constants.SecurityConstants;
import com.auth.main.shared.exception.ConflictException;
import com.auth.main.shared.exception.ErrorCode;
import com.auth.main.shared.exception.ForbiddenOperationException;
import com.auth.main.shared.exception.ResourceNotFoundException;
import com.auth.main.shared.exception.ValidationException;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AccountLifecycleService {

    private final JpaAuthUserRepository userRepository;
    private final JpaRefreshTokenRepository refreshTokenRepository;
    private final JpaUserRoleRepository userRoleRepository;
    private final VerificationTokenService verificationTokenService;
    private final PermissionEvaluationService permissionEvaluationService;
    private final TokenRevocationCacheService tokenRevocationCacheService;
    private final RateLimiterService rateLimiterService;
    private final OutboxService outboxService;
    private final PasswordEncoder passwordEncoder;
    private final AuthProperties authProperties;
    private final Clock clock;

    @Transactional
    public AccountStatusResponse verifyEmail(VerifyEmailRequest request, String clientIp) {
        rateLimiterService.checkAndIncrement(
                "verify-email",
                sanitizeKey(clientIp),
                authProperties.getSecurity().getLoginRateLimitMaxRequests(),
                authProperties.getSecurity().getLoginRateLimitWindow()
        );

        UUID userId = verificationTokenService.consumeToken(request.token(), VerificationTokenType.EMAIL_VERIFICATION);
        AuthUserEntity user = findUserOrThrow(userId);
        enforceNotDisabledForSelfService(user);

        AccountStatus previousStatus = user.getStatus();
        Instant now = clock.instant();
        int updated = userRepository.markEmailVerifiedAndActivateIfPending(userId, now);
        if (updated == 0) {
            throw new ConflictException(
                    ErrorCode.INVALID_ACCOUNT_STATE,
                    "Account cannot be verified in its current state"
            );
        }

        permissionEvaluationService.evictUserCache(userId);
        if (previousStatus == AccountStatus.PENDING_VERIFICATION) {
            enqueueAccountStatusChanged(userId, previousStatus, AccountStatus.ACTIVE, "EMAIL_VERIFIED");
        }
        return toResponse(findUserOrThrow(userId));
    }

    @Transactional
    public void resendVerification(ResendVerificationRequest request, String clientIp) {
        String normalizedEmail = normalizeEmail(request.email());
        rateLimiterService.checkAndIncrement(
                "resend-verification",
                sanitizeKey(clientIp) + ":" + normalizedEmail,
                authProperties.getSecurity().getRecoveryRateLimitMaxRequests(),
                authProperties.getSecurity().getRecoveryRateLimitWindow()
        );

        userRepository.findByEmailIgnoreCase(normalizedEmail).ifPresent(user -> {
            if (user.getStatus() == AccountStatus.PENDING_VERIFICATION && !user.isEmailVerified()) {
                verificationTokenService.issueAndDispatchEmailVerification(user.getId(), user.getEmail());
            }
        });
    }

    @Transactional
    public void forgotPassword(ForgotPasswordRequest request, String clientIp) {
        String normalizedEmail = normalizeEmail(request.email());
        rateLimiterService.checkAndIncrement(
                "forgot-password",
                sanitizeKey(clientIp) + ":" + normalizedEmail,
                authProperties.getSecurity().getRecoveryRateLimitMaxRequests(),
                authProperties.getSecurity().getRecoveryRateLimitWindow()
        );

        userRepository.findByEmailIgnoreCase(normalizedEmail).ifPresent(user -> {
            if (user.getStatus() == AccountStatus.ACTIVE || user.getStatus() == AccountStatus.PENDING_VERIFICATION) {
                verificationTokenService.issueAndDispatchPasswordReset(user.getId(), user.getEmail());
            }
        });
    }

    @Transactional
    public void resetPassword(ResetPasswordRequest request, String clientIp) {
        rateLimiterService.checkAndIncrement(
                "reset-password",
                sanitizeKey(clientIp),
                authProperties.getSecurity().getRecoveryRateLimitMaxRequests(),
                authProperties.getSecurity().getRecoveryRateLimitWindow()
        );

        PasswordPolicyValidator.validate(request.newPassword());
        UUID userId = verificationTokenService.consumeToken(request.token(), VerificationTokenType.PASSWORD_RESET);
        AuthUserEntity user = findUserOrThrow(userId);
        enforceNotDisabledForSelfService(user);

        if (passwordEncoder.matches(request.newPassword(), user.getPasswordHash())) {
            throw new ValidationException("New password must differ from current password");
        }

        Instant now = clock.instant();
        userRepository.updatePasswordHash(userId, passwordEncoder.encode(request.newPassword()), now);
        refreshTokenRepository.revokeAllActiveByUserId(userId, now, TokenRevocationReason.PASSWORD_RESET);
        tokenRevocationCacheService.revokeAllAccessTokensForUser(userId);
    }

    @Transactional(readOnly = true)
    public AccountStatusResponse getAccountStatus(UUID userId) {
        return toResponse(findUserOrThrow(userId));
    }

    @Transactional
    public AccountStatusResponse activateAccount(
            UUID userId,
            AccountStatusChangeRequest request,
            AuthenticatedUser actor
    ) {
        AuthUserEntity target = findUserOrThrow(userId);
        enforceActorCanManageAccount(userId, actor);

        AccountStatus previousStatus = target.getStatus();
        String reason = normalizeReason(request != null ? request.reason() : null, "ACTIVATED_BY_ADMIN");
        Instant now = clock.instant();

        int updated = userRepository.activateAtomically(userId, reason, now);
        if (updated == 0) {
            throw new ConflictException(ErrorCode.INVALID_ACCOUNT_STATE, "Account is already active");
        }

        permissionEvaluationService.evictUserCache(userId);
        enqueueAccountStatusChanged(userId, previousStatus, AccountStatus.ACTIVE, reason);
        return toResponse(findUserOrThrow(userId));
    }

    @Transactional
    public AccountStatusResponse suspendAccount(
            UUID userId,
            AccountStatusChangeRequest request,
            AuthenticatedUser actor
    ) {
        AuthUserEntity target = findUserOrThrow(userId);
        if (actor.userId().equals(userId)) {
            throw new ForbiddenOperationException(ErrorCode.FORBIDDEN, "You cannot suspend your own account");
        }
        enforceActorCanManageAccount(userId, actor);

        AccountStatus previousStatus = target.getStatus();
        String reason = normalizeReason(request != null ? request.reason() : null, "SUSPENDED_BY_ADMIN");
        Instant now = clock.instant();

        int updated = userRepository.suspendAtomically(userId, reason, now);
        if (updated == 0) {
            throw new ConflictException(
                    ErrorCode.INVALID_ACCOUNT_STATE,
                    "Only active or pending verification accounts can be suspended"
            );
        }

        revokeAllSessionsAndCache(userId, now, TokenRevocationReason.ACCOUNT_SUSPENDED);
        enqueueAccountStatusChanged(userId, previousStatus, AccountStatus.SUSPENDED, reason);
        return toResponse(findUserOrThrow(userId));
    }

    @Transactional
    public AccountStatusResponse deactivateAccount(
            UUID userId,
            AccountStatusChangeRequest request,
            AuthenticatedUser actor
    ) {
        AuthUserEntity target = findUserOrThrow(userId);
        if (actor.userId().equals(userId)) {
            if (isTargetSuperAdmin(userId)) {
                throw new ForbiddenOperationException(
                        ErrorCode.SYSTEM_RESOURCE_PROTECTED,
                        "Super administrator accounts cannot be self-deactivated"
                );
            }
        } else {
            enforceActorCanManageAccount(userId, actor);
        }

        AccountStatus previousStatus = target.getStatus();
        String defaultReason = actor.userId().equals(userId) ? "SELF_DEACTIVATED" : "DEACTIVATED_BY_ADMIN";
        String reason = normalizeReason(request != null ? request.reason() : null, defaultReason);
        Instant now = clock.instant();

        int updated = userRepository.deactivateAtomically(userId, reason, now);
        if (updated == 0) {
            throw new ConflictException(ErrorCode.INVALID_ACCOUNT_STATE, "Account is already deactivated");
        }

        revokeAllSessionsAndCache(userId, now, TokenRevocationReason.ACCOUNT_DEACTIVATED);
        enqueueAccountStatusChanged(userId, previousStatus, AccountStatus.DEACTIVATED, reason);
        return toResponse(findUserOrThrow(userId));
    }

    private void revokeAllSessionsAndCache(UUID userId, Instant now, TokenRevocationReason reason) {
        refreshTokenRepository.revokeAllActiveByUserId(userId, now, reason);
        tokenRevocationCacheService.revokeAllAccessTokensForUser(userId);
        permissionEvaluationService.evictUserCache(userId);
    }

    private void enqueueAccountStatusChanged(
            UUID userId,
            AccountStatus previousStatus,
            AccountStatus newStatus,
            String reason
    ) {
        outboxService.enqueue(
                "AuthUser",
                userId,
                MessagingConstants.EVENT_ACCOUNT_STATUS_CHANGED,
                MessagingConstants.ROUTING_ACCOUNT_STATUS_CHANGED,
                Map.of(
                        "userId", userId,
                        "previousStatus", previousStatus.name(),
                        "newStatus", newStatus.name(),
                        "reason", reason
                )
        );
    }

    private void enforceActorCanManageAccount(UUID targetUserId, AuthenticatedUser actor) {
        if (PrivilegeEscalationPolicy.isSuperAdmin(actor.roles())) {
            return;
        }
        List<JpaUserRoleRepository.UserRoleSummaryRow> roles = userRoleRepository.findAssignedRolesByUserId(targetUserId);
        int targetMaxHierarchy = roles.isEmpty() ? 0 : roles.get(0).getHierarchyLevel();
        if (targetMaxHierarchy >= actor.maxHierarchyLevel()) {
            throw new ForbiddenOperationException(
                    ErrorCode.PRIVILEGE_ESCALATION_DENIED,
                    "Cannot manage an account at or above your privilege level"
            );
        }
    }

    private boolean isTargetSuperAdmin(UUID userId) {
        List<JpaUserRoleRepository.UserRoleSummaryRow> roles = userRoleRepository.findAssignedRolesByUserId(userId);
        for (JpaUserRoleRepository.UserRoleSummaryRow row : roles) {
            if (SecurityConstants.ROLE_SUPER_ADMIN.equals(row.getRoleName())) {
                return true;
            }
        }
        return false;
    }

    private void enforceNotDisabledForSelfService(AuthUserEntity user) {
        if (user.getStatus() == AccountStatus.SUSPENDED) {
            throw new ForbiddenOperationException(ErrorCode.ACCOUNT_SUSPENDED, "Account has been suspended");
        }
        if (user.getStatus() == AccountStatus.DEACTIVATED) {
            throw new ForbiddenOperationException(ErrorCode.ACCOUNT_DEACTIVATED, "Account has been deactivated");
        }
    }

    private AuthUserEntity findUserOrThrow(UUID userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.USER_NOT_FOUND, "User account not found"));
    }

    private AccountStatusResponse toResponse(AuthUserEntity entity) {
        return new AccountStatusResponse(
                entity.getId(),
                entity.getEmail(),
                entity.getStatus(),
                entity.isEmailVerified(),
                entity.getEmailVerifiedAt(),
                entity.getLockedUntil(),
                entity.getLastLoginAt(),
                entity.getPasswordChangedAt(),
                entity.getStatusReason(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }

    private String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private String normalizeReason(String reason, String fallback) {
        if (reason == null || reason.isBlank()) {
            return fallback;
        }
        String trimmed = reason.trim();
        return trimmed.length() <= 255 ? trimmed : trimmed.substring(0, 255);
    }

    private String sanitizeKey(String value) {
        return (value == null || value.isBlank()) ? "unknown" : value.trim();
    }
}
