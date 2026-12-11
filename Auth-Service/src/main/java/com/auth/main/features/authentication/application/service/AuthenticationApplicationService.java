package com.auth.main.features.authentication.application.service;

import com.auth.main.features.authentication.api.dto.request.ChangePasswordRequest;
import com.auth.main.features.authentication.api.dto.request.LoginRequest;
import com.auth.main.features.authentication.api.dto.request.LogoutRequest;
import com.auth.main.features.authentication.api.dto.request.RefreshTokenRequest;
import com.auth.main.features.authentication.api.dto.request.RegisterRequest;
import com.auth.main.features.authentication.api.dto.response.AuthTokenResponse;
import com.auth.main.features.authentication.api.dto.response.RegisterResponse;
import com.auth.main.features.authentication.api.dto.response.UserSummaryResponse;
import com.auth.main.features.authentication.application.port.out.UserRoleAssignmentPort;
import com.auth.main.features.authentication.application.port.out.VerificationDispatchPort;
import com.auth.main.features.authentication.domain.enums.AccountStatus;
import com.auth.main.features.authentication.domain.enums.TokenRevocationReason;
import com.auth.main.features.authentication.domain.service.PasswordPolicyValidator;
import com.auth.main.features.authentication.infrastructure.persistence.entity.AuthUserEntity;
import com.auth.main.features.authentication.infrastructure.persistence.entity.RefreshTokenEntity;
import com.auth.main.features.authentication.infrastructure.persistence.repository.JpaAuthUserRepository;
import com.auth.main.features.authentication.infrastructure.persistence.repository.JpaRefreshTokenRepository;
import com.auth.main.infrastructure.cache.RateLimiterService;
import com.auth.main.infrastructure.config.AuthProperties;
import com.auth.main.infrastructure.messaging.OutboxService;
import com.auth.main.infrastructure.security.AuthenticatedUser;
import com.auth.main.infrastructure.security.JwtTokenService;
import com.auth.main.infrastructure.security.TokenRevocationCacheService;
import com.auth.main.shared.constants.MessagingConstants;
import com.auth.main.shared.constants.SecurityConstants;
import com.auth.main.shared.exception.AuthenticationFailedException;
import com.auth.main.shared.exception.ConflictException;
import com.auth.main.shared.exception.ErrorCode;
import com.auth.main.shared.exception.ForbiddenOperationException;
import com.auth.main.shared.exception.ResourceNotFoundException;
import com.auth.main.shared.exception.TokenException;
import com.auth.main.shared.exception.ValidationException;
import com.auth.main.shared.utility.HashUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuthenticationApplicationService {

    private static final int REFRESH_TOKEN_BYTES = 48;

    private final JpaAuthUserRepository userRepository;
    private final JpaRefreshTokenRepository refreshTokenRepository;
    private final UserRoleAssignmentPort userRoleAssignmentPort;
    private final VerificationDispatchPort verificationDispatchPort;
    private final SecurityAuditTransactionHelper securityAuditHelper;
    private final JwtTokenService jwtTokenService;
    private final TokenRevocationCacheService tokenRevocationCacheService;
    private final RateLimiterService rateLimiterService;
    private final OutboxService outboxService;
    private final PasswordEncoder passwordEncoder;
    private final AuthProperties authProperties;
    private final Clock clock;

    @Transactional
    public RegisterResponse register(RegisterRequest request, String clientIp) {
        String normalizedEmail = normalizeEmail(request.email());
        rateLimiterService.checkAndIncrement(
                "register",
                sanitizeKey(clientIp),
                authProperties.getSecurity().getLoginRateLimitMaxRequests(),
                authProperties.getSecurity().getLoginRateLimitWindow()
        );

        PasswordPolicyValidator.validate(request.password());
        String roleName = resolveRegistrationRole(request.accountType());

        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new ConflictException(ErrorCode.EMAIL_ALREADY_EXISTS, "An account with this email already exists");
        }

        Instant now = clock.instant();
        boolean requireVerification = authProperties.getVerification().isRequireEmailVerification();

        AuthUserEntity entity = new AuthUserEntity();
        entity.setId(UUID.randomUUID());
        entity.setEmail(normalizedEmail);
        entity.setPasswordHash(passwordEncoder.encode(request.password()));
        entity.setStatus(requireVerification ? AccountStatus.PENDING_VERIFICATION : AccountStatus.ACTIVE);
        entity.setEmailVerified(!requireVerification);
        entity.setEmailVerifiedAt(requireVerification ? null : now);
        entity.setFailedLoginAttempts(0);
        entity.setPasswordChangedAt(now);
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);

        try {
            userRepository.saveAndFlush(entity);
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException(ErrorCode.EMAIL_ALREADY_EXISTS, "An account with this email already exists");
        }

        userRoleAssignmentPort.assignDefaultRole(entity.getId(), roleName);
        outboxService.enqueue(
                "AuthUser",
                entity.getId(),
                MessagingConstants.EVENT_ACCOUNT_REGISTERED,
                MessagingConstants.ROUTING_ACCOUNT_REGISTERED,
                java.util.Map.of(
                        "userId", entity.getId(),
                        "email", normalizedEmail,
                        "roles", Set.of(roleName),
                        "status", entity.getStatus().name(),
                        "emailVerified", entity.isEmailVerified()
                )
        );
        if (requireVerification) {
            verificationDispatchPort.issueAndDispatchEmailVerification(entity.getId(), normalizedEmail);
        }

        return new RegisterResponse(
                entity.getId(),
                entity.getEmail(),
                entity.getStatus(),
                entity.isEmailVerified(),
                Set.of(roleName)
        );
    }

    @Transactional
    public AuthTokenResponse login(LoginRequest request, String clientIp, String userAgent) {
        String normalizedEmail = normalizeEmail(request.email());
        rateLimiterService.checkAndIncrement(
                "login",
                sanitizeKey(clientIp) + ":" + normalizedEmail,
                authProperties.getSecurity().getLoginRateLimitMaxRequests(),
                authProperties.getSecurity().getLoginRateLimitWindow()
        );

        AuthUserEntity user = userRepository.findByEmailIgnoreCase(normalizedEmail)
                .orElseThrow(() -> new AuthenticationFailedException(
                        ErrorCode.INVALID_CREDENTIALS,
                        "Invalid email or password"
                ));

        Instant now = clock.instant();
        if (user.getLockedUntil() != null && user.getLockedUntil().isAfter(now)) {
            throw new ForbiddenOperationException(
                    ErrorCode.ACCOUNT_LOCKED,
                    "Account is temporarily locked due to repeated failed login attempts"
                );
        }

        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            securityAuditHelper.recordFailedLogin(user.getId());
            throw new AuthenticationFailedException(ErrorCode.INVALID_CREDENTIALS, "Invalid email or password");
        }

        enforceAccountIsActive(user);
        userRepository.recordSuccessfulLogin(user.getId(), now);

        UserRoleAssignmentPort.UserAuthoritiesSnapshot authorities =
                userRoleAssignmentPort.loadActiveAuthorities(user.getId());

        return issueSessionTokens(user, authorities, clientIp, userAgent, UUID.randomUUID(), now);
    }

    @Transactional
    public AuthTokenResponse refresh(RefreshTokenRequest request, String clientIp, String userAgent) {
        String tokenHash = HashUtils.sha256Hex(request.refreshToken().trim());
        RefreshTokenEntity existing = refreshTokenRepository.findByTokenHash(tokenHash)
                .orElseThrow(() -> new TokenException(ErrorCode.TOKEN_INVALID, "Invalid refresh token"));

        Instant now = clock.instant();
        if (existing.getRevokedAt() != null) {
            if (existing.getRevocationReason() == TokenRevocationReason.ROTATED) {
                log.warn("Refresh token reuse detected for userId={} familyId={}", existing.getUserId(), existing.getFamilyId());
                securityAuditHelper.revokeTokenFamilyOnReuse(existing.getFamilyId());
                tokenRevocationCacheService.revokeAllAccessTokensForUser(existing.getUserId());
                throw new TokenException(
                        ErrorCode.TOKEN_REUSE_DETECTED,
                        "Refresh token reuse detected. Active session family has been revoked"
                );
            }
            throw new TokenException(ErrorCode.TOKEN_REVOKED, "Refresh token has been revoked");
        }

        if (!existing.getExpiresAt().isAfter(now)) {
            throw new TokenException(ErrorCode.TOKEN_EXPIRED, "Refresh token has expired");
        }

        AuthUserEntity user = userRepository.findById(existing.getUserId())
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.USER_NOT_FOUND, "User account not found"));

        enforceAccountIsActive(user);

        String nextRawRefreshToken = HashUtils.generateOpaqueToken(REFRESH_TOKEN_BYTES);
        String nextTokenHash = HashUtils.sha256Hex(nextRawRefreshToken);

        int updated = refreshTokenRepository.rotateAtomically(
                existing.getId(),
                existing.getVersion(),
                now,
                nextTokenHash
        );
        if (updated == 0) {
            securityAuditHelper.revokeTokenFamilyOnReuse(existing.getFamilyId());
            tokenRevocationCacheService.revokeAllAccessTokensForUser(existing.getUserId());
            throw new TokenException(
                    ErrorCode.TOKEN_REUSE_DETECTED,
                    "Concurrent refresh token rotation detected. Session family revoked"
            );
        }

        RefreshTokenEntity rotatedEntity = buildRefreshTokenEntity(
                user.getId(),
                existing.getFamilyId(),
                nextTokenHash,
                clientIp,
                userAgent,
                now
        );
        refreshTokenRepository.save(rotatedEntity);

        UserRoleAssignmentPort.UserAuthoritiesSnapshot authorities =
                userRoleAssignmentPort.loadActiveAuthorities(user.getId());

        String accessToken = jwtTokenService.generateAccessToken(
                user.getId(),
                user.getEmail(),
                List.copyOf(authorities.roles())
        );

        return new AuthTokenResponse(
                accessToken,
                nextRawRefreshToken,
                "Bearer",
                authProperties.getJwt().getAccessTokenTtl().toSeconds(),
                new UserSummaryResponse(
                        user.getId(),
                        user.getEmail(),
                        user.getStatus(),
                        user.isEmailVerified(),
                        authorities.roles(),
                        authorities.permissions()
                )
        );
    }

    @Transactional
    public void logout(AuthenticatedUser currentUser, LogoutRequest request) {
        Instant expiresAt = clock.instant().plus(authProperties.getJwt().getAccessTokenTtl());
        tokenRevocationCacheService.blacklistAccessToken(currentUser.jti(), expiresAt);

        if (request != null && request.refreshToken() != null && !request.refreshToken().isBlank()) {
            String tokenHash = HashUtils.sha256Hex(request.refreshToken().trim());
            refreshTokenRepository.revokeSingleTokenForUser(
                    tokenHash,
                    currentUser.userId(),
                    clock.instant(),
                    TokenRevocationReason.LOGOUT
            );
        }
    }

    @Transactional
    public void logoutAll(AuthenticatedUser currentUser) {
        Instant now = clock.instant();
        refreshTokenRepository.revokeAllActiveByUserId(
                currentUser.userId(),
                now,
                TokenRevocationReason.LOGOUT_ALL
        );
        tokenRevocationCacheService.revokeAllAccessTokensForUser(currentUser.userId());
    }

    @Transactional
    public void changePassword(AuthenticatedUser currentUser, ChangePasswordRequest request) {
        AuthUserEntity user = userRepository.findById(currentUser.userId())
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.USER_NOT_FOUND, "User account not found"));

        if (!passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw new AuthenticationFailedException(ErrorCode.INVALID_CREDENTIALS, "Current password is incorrect");
        }
        if (passwordEncoder.matches(request.newPassword(), user.getPasswordHash())) {
            throw new ValidationException("New password must differ from current password");
        }
        PasswordPolicyValidator.validate(request.newPassword());

        Instant now = clock.instant();
        userRepository.updatePasswordHash(user.getId(), passwordEncoder.encode(request.newPassword()), now);
        refreshTokenRepository.revokeAllActiveByUserId(user.getId(), now, TokenRevocationReason.PASSWORD_CHANGED);
        tokenRevocationCacheService.revokeAllAccessTokensForUser(user.getId());
    }

    @Transactional(readOnly = true)
    public UserSummaryResponse getCurrentUserSummary(AuthenticatedUser currentUser) {
        AuthUserEntity user = userRepository.findById(currentUser.userId())
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.USER_NOT_FOUND, "User account not found"));
        return new UserSummaryResponse(
                user.getId(),
                user.getEmail(),
                user.getStatus(),
                user.isEmailVerified(),
                currentUser.roles(),
                currentUser.permissions()
        );
    }

    private AuthTokenResponse issueSessionTokens(
            AuthUserEntity user,
            UserRoleAssignmentPort.UserAuthoritiesSnapshot authorities,
            String clientIp,
            String userAgent,
            UUID familyId,
            Instant now
    ) {
        String rawRefreshToken = HashUtils.generateOpaqueToken(REFRESH_TOKEN_BYTES);
        String refreshTokenHash = HashUtils.sha256Hex(rawRefreshToken);

        RefreshTokenEntity refreshEntity = buildRefreshTokenEntity(
                user.getId(),
                familyId,
                refreshTokenHash,
                clientIp,
                userAgent,
                now
        );
        refreshTokenRepository.save(refreshEntity);

        String accessToken = jwtTokenService.generateAccessToken(
                user.getId(),
                user.getEmail(),
                List.copyOf(authorities.roles())
        );

        return new AuthTokenResponse(
                accessToken,
                rawRefreshToken,
                "Bearer",
                authProperties.getJwt().getAccessTokenTtl().toSeconds(),
                new UserSummaryResponse(
                        user.getId(),
                        user.getEmail(),
                        user.getStatus(),
                        user.isEmailVerified(),
                        authorities.roles(),
                        authorities.permissions()
                )
        );
    }

    private RefreshTokenEntity buildRefreshTokenEntity(
            UUID userId,
            UUID familyId,
            String tokenHash,
            String clientIp,
            String userAgent,
            Instant now
    ) {
        RefreshTokenEntity entity = new RefreshTokenEntity();
        entity.setId(UUID.randomUUID());
        entity.setUserId(userId);
        entity.setFamilyId(familyId);
        entity.setTokenHash(tokenHash);
        entity.setExpiresAt(now.plus(authProperties.getJwt().getRefreshTokenTtl()));
        entity.setCreatedIp(truncate(clientIp, 64));
        entity.setUserAgent(truncate(userAgent, 255));
        entity.setCreatedAt(now);
        return entity;
    }

    private void enforceAccountIsActive(AuthUserEntity user) {
        switch (user.getStatus()) {
            case ACTIVE -> {
                if (authProperties.getVerification().isRequireEmailVerification() && !user.isEmailVerified()) {
                    throw new ForbiddenOperationException(ErrorCode.ACCOUNT_NOT_VERIFIED, "Email address is not verified");
                }
            }
            case PENDING_VERIFICATION -> throw new ForbiddenOperationException(
                    ErrorCode.ACCOUNT_NOT_VERIFIED,
                    "Please verify your email address before signing in"
            );
            case SUSPENDED -> throw new ForbiddenOperationException(
                    ErrorCode.ACCOUNT_SUSPENDED,
                    "Account has been suspended"
            );
            case DEACTIVATED -> throw new ForbiddenOperationException(
                    ErrorCode.ACCOUNT_DEACTIVATED,
                    "Account has been deactivated"
            );
        }
    }

    private String resolveRegistrationRole(String accountType) {
        if (accountType == null || accountType.isBlank()) {
            return SecurityConstants.ROLE_CUSTOMER;
        }
        String normalized = accountType.trim().toUpperCase(Locale.ROOT);
        return switch (normalized) {
            case "CUSTOMER" -> SecurityConstants.ROLE_CUSTOMER;
            case "EMPLOYEE" -> SecurityConstants.ROLE_EMPLOYEE;
            default -> throw new ForbiddenOperationException(
                    ErrorCode.PRIVILEGE_ESCALATION_DENIED,
                    "Self-registration is restricted to CUSTOMER or EMPLOYEE accounts"
            );
        };
    }

    private String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private String sanitizeKey(String value) {
        return (value == null || value.isBlank()) ? "unknown" : value.trim();
    }

    private String truncate(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}
