package com.auth.main.features.authentication.application.service;

import com.auth.main.features.authentication.api.dto.request.LoginRequest;
import com.auth.main.features.authentication.api.dto.request.RefreshTokenRequest;
import com.auth.main.features.authentication.api.dto.request.RegisterRequest;
import com.auth.main.features.authentication.api.dto.response.AuthTokenResponse;
import com.auth.main.features.authentication.api.dto.response.RegisterResponse;
import com.auth.main.features.authentication.application.port.out.UserRoleAssignmentPort;
import com.auth.main.features.authentication.application.port.out.VerificationDispatchPort;
import com.auth.main.features.authentication.domain.enums.AccountStatus;
import com.auth.main.features.authentication.domain.enums.TokenRevocationReason;
import com.auth.main.features.authentication.infrastructure.persistence.entity.AuthUserEntity;
import com.auth.main.features.authentication.infrastructure.persistence.entity.RefreshTokenEntity;
import com.auth.main.features.authentication.infrastructure.persistence.repository.JpaAuthUserRepository;
import com.auth.main.features.authentication.infrastructure.persistence.repository.JpaRefreshTokenRepository;
import com.auth.main.infrastructure.cache.RateLimiterService;
import com.auth.main.infrastructure.config.AuthProperties;
import com.auth.main.infrastructure.messaging.OutboxService;
import com.auth.main.infrastructure.security.JwtTokenService;
import com.auth.main.infrastructure.security.TokenRevocationCacheService;
import com.auth.main.shared.constants.MessagingConstants;
import com.auth.main.shared.constants.SecurityConstants;
import com.auth.main.shared.exception.AuthenticationFailedException;
import com.auth.main.shared.exception.ErrorCode;
import com.auth.main.shared.exception.ForbiddenOperationException;
import com.auth.main.shared.exception.TokenException;
import com.auth.main.shared.utility.HashUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthenticationApplicationServiceTest {

    @Mock
    private JpaAuthUserRepository userRepository;
    @Mock
    private JpaRefreshTokenRepository refreshTokenRepository;
    @Mock
    private UserRoleAssignmentPort userRoleAssignmentPort;
    @Mock
    private VerificationDispatchPort verificationDispatchPort;
    @Mock
    private SecurityAuditTransactionHelper securityAuditHelper;
    @Mock
    private TokenRevocationCacheService tokenRevocationCacheService;
    @Mock
    private RateLimiterService rateLimiterService;
    @Mock
    private OutboxService outboxService;
    @Mock
    private PasswordEncoder passwordEncoder;

    private AuthProperties authProperties;
    private JwtTokenService jwtTokenService;
    private Instant fixedNow;
    private AuthenticationApplicationService service;

    @BeforeEach
    void setUp() {
        fixedNow = Instant.parse("2026-12-08T12:00:00Z");
        Clock clock = Clock.fixed(fixedNow, ZoneOffset.UTC);

        authProperties = new AuthProperties();
        authProperties.getJwt().setIssuer("kaamio-auth-unit");
        authProperties.getJwt().setSecret("unit-test-jwt-secret-key-minimum-64-characters-long-2026-auth!");
        jwtTokenService = new JwtTokenService(authProperties, clock);

        service = new AuthenticationApplicationService(
                userRepository,
                refreshTokenRepository,
                userRoleAssignmentPort,
                verificationDispatchPort,
                securityAuditHelper,
                jwtTokenService,
                tokenRevocationCacheService,
                rateLimiterService,
                outboxService,
                passwordEncoder,
                authProperties,
                clock
        );
    }

    @Test
    void registerAssignsDefaultRoleAndDispatchesVerification() {
        when(userRepository.existsByEmailIgnoreCase("alice@kaamio.test")).thenReturn(false);
        when(passwordEncoder.encode("Str0ng!Pass")).thenReturn("hashed");
        when(userRepository.saveAndFlush(any(AuthUserEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        RegisterResponse response = service.register(
                new RegisterRequest("Alice@Kaamio.Test ", "Str0ng!Pass", "CUSTOMER"),
                "127.0.0.1"
        );

        assertEquals("alice@kaamio.test", response.email());
        assertEquals(AccountStatus.PENDING_VERIFICATION, response.status());
        assertFalse(response.emailVerified());
        assertEquals(Set.of(SecurityConstants.ROLE_CUSTOMER), response.roles());
        verify(userRoleAssignmentPort).assignDefaultRole(response.userId(), SecurityConstants.ROLE_CUSTOMER);
        verify(outboxService).enqueue(
                eq("AuthUser"),
                eq(response.userId()),
                eq(MessagingConstants.EVENT_ACCOUNT_REGISTERED),
                eq(MessagingConstants.ROUTING_ACCOUNT_REGISTERED),
                any(java.util.Map.class)
        );
        verify(verificationDispatchPort).issueAndDispatchEmailVerification(response.userId(), "alice@kaamio.test");
    }

    @Test
    void registerBlocksAdminSelfRegistration() {
        ForbiddenOperationException ex = assertThrows(
                ForbiddenOperationException.class,
                () -> service.register(new RegisterRequest("admin@kaamio.test", "Str0ng!Pass", "ADMIN"), "127.0.0.1")
        );
        assertEquals(ErrorCode.PRIVILEGE_ESCALATION_DENIED, ex.getErrorCode());
    }

    @Test
    void loginRecordsFailedAttemptWithoutLeakingUnverifiedStatusOnWrongPassword() {
        AuthUserEntity pendingUser = buildUser(AccountStatus.PENDING_VERIFICATION, false);
        when(userRepository.findByEmailIgnoreCase("user@kaamio.test")).thenReturn(Optional.of(pendingUser));
        when(passwordEncoder.matches("Wrong!Pass1", "hashed")).thenReturn(false);

        AuthenticationFailedException ex = assertThrows(
                AuthenticationFailedException.class,
                () -> service.login(new LoginRequest("user@kaamio.test", "Wrong!Pass1"), "10.0.0.1", "JUnit")
        );
        assertEquals(ErrorCode.INVALID_CREDENTIALS, ex.getErrorCode());
        verify(securityAuditHelper).recordFailedLogin(pendingUser.getId());
    }

    @Test
    void loginRejectsLockedAccountImmediately() {
        AuthUserEntity lockedUser = buildUser(AccountStatus.ACTIVE, true);
        lockedUser.setLockedUntil(fixedNow.plusSeconds(300));
        when(userRepository.findByEmailIgnoreCase("user@kaamio.test")).thenReturn(Optional.of(lockedUser));

        ForbiddenOperationException ex = assertThrows(
                ForbiddenOperationException.class,
                () -> service.login(new LoginRequest("user@kaamio.test", "Str0ng!Pass"), "10.0.0.1", "JUnit")
        );
        assertEquals(ErrorCode.ACCOUNT_LOCKED, ex.getErrorCode());
    }

    @Test
    void refreshRotatesTokenAndDetectsReuseAcrossFamily() {
        UUID userId = UUID.randomUUID();
        UUID familyId = UUID.randomUUID();
        String rawToken = "opaque-refresh-token-value";
        String tokenHash = HashUtils.sha256Hex(rawToken);

        RefreshTokenEntity existing = new RefreshTokenEntity();
        existing.setId(UUID.randomUUID());
        existing.setUserId(userId);
        existing.setFamilyId(familyId);
        existing.setTokenHash(tokenHash);
        existing.setExpiresAt(fixedNow.plusSeconds(3600));
        existing.setVersion(0L);

        AuthUserEntity user = buildUser(AccountStatus.ACTIVE, true);
        user.setId(userId);

        when(refreshTokenRepository.findByTokenHash(tokenHash)).thenReturn(Optional.of(existing));
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(refreshTokenRepository.rotateAtomically(eq(existing.getId()), eq(0L), eq(fixedNow), anyString())).thenReturn(1);
        when(userRoleAssignmentPort.loadActiveAuthorities(userId)).thenReturn(
                new UserRoleAssignmentPort.UserAuthoritiesSnapshot(Set.of("ROLE_CUSTOMER"), Set.of("auth:self:manage"), 10)
        );

        AuthTokenResponse response = service.refresh(new RefreshTokenRequest(rawToken), "10.0.0.1", "JUnit");
        assertNotEquals(rawToken, response.refreshToken());
        verify(refreshTokenRepository).save(any(RefreshTokenEntity.class));

        // Reusing already rotated token triggers family revocation
        existing.setRevokedAt(fixedNow);
        existing.setRevocationReason(TokenRevocationReason.ROTATED);
        TokenException reuseEx = assertThrows(
                TokenException.class,
                () -> service.refresh(new RefreshTokenRequest(rawToken), "10.0.0.1", "JUnit")
        );
        assertEquals(ErrorCode.TOKEN_REUSE_DETECTED, reuseEx.getErrorCode());
        verify(securityAuditHelper).revokeTokenFamilyOnReuse(familyId);
        verify(tokenRevocationCacheService).revokeAllAccessTokensForUser(userId);
    }

    @Test
    void refreshConcurrentRaceRevokesTokenFamily() {
        UUID userId = UUID.randomUUID();
        UUID familyId = UUID.randomUUID();
        String rawToken = "race-refresh-token";
        String tokenHash = HashUtils.sha256Hex(rawToken);

        RefreshTokenEntity existing = new RefreshTokenEntity();
        existing.setId(UUID.randomUUID());
        existing.setUserId(userId);
        existing.setFamilyId(familyId);
        existing.setTokenHash(tokenHash);
        existing.setExpiresAt(fixedNow.plusSeconds(3600));
        existing.setVersion(0L);

        AuthUserEntity user = buildUser(AccountStatus.ACTIVE, true);
        user.setId(userId);

        when(refreshTokenRepository.findByTokenHash(tokenHash)).thenReturn(Optional.of(existing));
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(refreshTokenRepository.rotateAtomically(eq(existing.getId()), eq(0L), eq(fixedNow), anyString())).thenReturn(0);

        TokenException ex = assertThrows(
                TokenException.class,
                () -> service.refresh(new RefreshTokenRequest(rawToken), "10.0.0.1", "JUnit")
        );
        assertEquals(ErrorCode.TOKEN_REUSE_DETECTED, ex.getErrorCode());
        verify(securityAuditHelper).revokeTokenFamilyOnReuse(familyId);
        verify(tokenRevocationCacheService).revokeAllAccessTokensForUser(userId);
    }

    private AuthUserEntity buildUser(AccountStatus status, boolean emailVerified) {
        AuthUserEntity user = new AuthUserEntity();
        user.setId(UUID.randomUUID());
        user.setEmail("user@kaamio.test");
        user.setPasswordHash("hashed");
        user.setStatus(status);
        user.setEmailVerified(emailVerified);
        return user;
    }
}
