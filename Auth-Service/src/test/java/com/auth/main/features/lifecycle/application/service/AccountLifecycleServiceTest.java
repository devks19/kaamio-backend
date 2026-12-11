package com.auth.main.features.lifecycle.application.service;

import com.auth.main.features.authentication.domain.enums.AccountStatus;
import com.auth.main.features.authentication.domain.enums.TokenRevocationReason;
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
import com.auth.main.features.rbac.infrastructure.persistence.repository.JpaUserRoleRepository;
import com.auth.main.infrastructure.cache.RateLimiterService;
import com.auth.main.infrastructure.config.AuthProperties;
import com.auth.main.infrastructure.messaging.OutboxService;
import com.auth.main.infrastructure.security.AuthenticatedUser;
import com.auth.main.infrastructure.security.TokenRevocationCacheService;
import com.auth.main.shared.constants.MessagingConstants;
import com.auth.main.shared.exception.ConflictException;
import com.auth.main.shared.exception.ErrorCode;
import com.auth.main.shared.exception.ForbiddenOperationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AccountLifecycleServiceTest {

    @Mock
    private JpaAuthUserRepository userRepository;
    @Mock
    private JpaRefreshTokenRepository refreshTokenRepository;
    @Mock
    private JpaUserRoleRepository userRoleRepository;
    @Mock
    private VerificationTokenService verificationTokenService;
    @Mock
    private PermissionEvaluationService permissionEvaluationService;
    @Mock
    private TokenRevocationCacheService tokenRevocationCacheService;
    @Mock
    private RateLimiterService rateLimiterService;
    @Mock
    private OutboxService outboxService;
    @Mock
    private PasswordEncoder passwordEncoder;

    private Instant fixedNow;
    private AccountLifecycleService service;

    @BeforeEach
    void setUp() {
        fixedNow = Instant.parse("2026-12-08T12:00:00Z");
        service = new AccountLifecycleService(
                userRepository,
                refreshTokenRepository,
                userRoleRepository,
                verificationTokenService,
                permissionEvaluationService,
                tokenRevocationCacheService,
                rateLimiterService,
                outboxService,
                passwordEncoder,
                new AuthProperties(),
                Clock.fixed(fixedNow, ZoneOffset.UTC)
        );
    }

    @Test
    void verifyEmailActivatesPendingAccountAndEvictsCache() {
        UUID userId = UUID.randomUUID();
        AuthUserEntity pending = user(userId, AccountStatus.PENDING_VERIFICATION, false);
        AuthUserEntity active = user(userId, AccountStatus.ACTIVE, true);

        when(verificationTokenService.consumeToken("raw-token", VerificationTokenType.EMAIL_VERIFICATION))
                .thenReturn(userId);
        when(userRepository.findById(userId)).thenReturn(Optional.of(pending), Optional.of(active));
        when(userRepository.markEmailVerifiedAndActivateIfPending(userId, fixedNow)).thenReturn(1);

        AccountStatusResponse response = service.verifyEmail(new VerifyEmailRequest("raw-token"), "127.0.0.1");

        assertEquals(AccountStatus.ACTIVE, response.status());
        verify(permissionEvaluationService).evictUserCache(userId);
        verify(outboxService).enqueue(
                eq("AuthUser"),
                eq(userId),
                eq(MessagingConstants.EVENT_ACCOUNT_STATUS_CHANGED),
                eq(MessagingConstants.ROUTING_ACCOUNT_STATUS_CHANGED),
                any(java.util.Map.class)
        );
    }

    @Test
    void resendVerificationAndForgotPasswordDoNotLeakUnknownEmails() {
        when(userRepository.findByEmailIgnoreCase("missing@kaamio.test")).thenReturn(Optional.empty());

        assertDoesNotThrow(() -> service.resendVerification(new ResendVerificationRequest("missing@kaamio.test"), "127.0.0.1"));
        assertDoesNotThrow(() -> service.forgotPassword(new ForgotPasswordRequest("missing@kaamio.test"), "127.0.0.1"));
        verify(verificationTokenService, never()).issueAndDispatchEmailVerification(any(), any());
        verify(verificationTokenService, never()).issueAndDispatchPasswordReset(any(), any());
    }

    @Test
    void resetPasswordRevokesAllRefreshAndAccessTokens() {
        UUID userId = UUID.randomUUID();
        AuthUserEntity active = user(userId, AccountStatus.ACTIVE, true);

        when(verificationTokenService.consumeToken("reset-tok", VerificationTokenType.PASSWORD_RESET)).thenReturn(userId);
        when(userRepository.findById(userId)).thenReturn(Optional.of(active));
        when(passwordEncoder.matches("NewStr0ng!Pass", "hashed")).thenReturn(false);
        when(passwordEncoder.encode("NewStr0ng!Pass")).thenReturn("new-hashed");

        service.resetPassword(new ResetPasswordRequest("reset-tok", "NewStr0ng!Pass"), "127.0.0.1");

        verify(userRepository).updatePasswordHash(userId, "new-hashed", fixedNow);
        verify(refreshTokenRepository).revokeAllActiveByUserId(userId, fixedNow, TokenRevocationReason.PASSWORD_RESET);
        verify(tokenRevocationCacheService).revokeAllAccessTokensForUser(userId);
    }

    @Test
    void adminCannotSuspendPeerOrHigherPrivilegeAccount() {
        UUID targetId = UUID.randomUUID();
        AuthUserEntity target = user(targetId, AccountStatus.ACTIVE, true);
        when(userRepository.findById(targetId)).thenReturn(Optional.of(target));

        JpaUserRoleRepository.UserRoleSummaryRow targetAdminRole = mock(JpaUserRoleRepository.UserRoleSummaryRow.class);
        when(targetAdminRole.getHierarchyLevel()).thenReturn(80);
        when(userRoleRepository.findAssignedRolesByUserId(targetId)).thenReturn(List.of(targetAdminRole));

        AuthenticatedUser actorAdmin = new AuthenticatedUser(
                UUID.randomUUID(), "admin@kaamio.test", "jti",
                Set.of("ROLE_ADMIN"), Set.of("auth:account:suspend"), 80
        );

        ForbiddenOperationException ex = assertThrows(
                ForbiddenOperationException.class,
                () -> service.suspendAccount(targetId, new AccountStatusChangeRequest("test"), actorAdmin)
        );
        assertEquals(ErrorCode.PRIVILEGE_ESCALATION_DENIED, ex.getErrorCode());
    }

    @Test
    void activateAlreadyActiveAccountThrowsConflict() {
        UUID targetId = UUID.randomUUID();
        AuthUserEntity target = user(targetId, AccountStatus.ACTIVE, true);
        when(userRepository.findById(targetId)).thenReturn(Optional.of(target));
        when(userRepository.activateAtomically(targetId, "ACTIVATED_BY_ADMIN", fixedNow)).thenReturn(0);

        AuthenticatedUser superAdmin = new AuthenticatedUser(
                UUID.randomUUID(), "super@kaamio.test", "jti",
                Set.of("ROLE_SUPER_ADMIN"), Set.of("auth:account:activate"), 100
        );

        ConflictException ex = assertThrows(
                ConflictException.class,
                () -> service.activateAccount(targetId, null, superAdmin)
        );
        assertEquals(ErrorCode.INVALID_ACCOUNT_STATE, ex.getErrorCode());
    }

    private AuthUserEntity user(UUID id, AccountStatus status, boolean verified) {
        AuthUserEntity entity = new AuthUserEntity();
        entity.setId(id);
        entity.setEmail("user@kaamio.test");
        entity.setPasswordHash("hashed");
        entity.setStatus(status);
        entity.setEmailVerified(verified);
        return entity;
    }
}
