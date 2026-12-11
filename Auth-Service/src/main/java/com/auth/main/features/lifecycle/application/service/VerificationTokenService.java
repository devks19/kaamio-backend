package com.auth.main.features.lifecycle.application.service;

import com.auth.main.features.authentication.application.port.out.VerificationDispatchPort;
import com.auth.main.features.lifecycle.application.port.out.NotificationDispatchPort;
import com.auth.main.features.lifecycle.domain.enums.VerificationTokenType;
import com.auth.main.features.lifecycle.infrastructure.persistence.entity.VerificationTokenEntity;
import com.auth.main.features.lifecycle.infrastructure.persistence.repository.JpaVerificationTokenRepository;
import com.auth.main.infrastructure.config.AuthProperties;
import com.auth.main.shared.exception.ErrorCode;
import com.auth.main.shared.exception.TokenException;
import com.auth.main.shared.utility.HashUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class VerificationTokenService implements VerificationDispatchPort {

    private static final int TOKEN_BYTE_LENGTH = 32;

    private final JpaVerificationTokenRepository tokenRepository;
    private final NotificationDispatchPort notificationDispatchPort;
    private final AuthProperties authProperties;
    private final Clock clock;

    @Override
    @Transactional
    public void issueAndDispatchEmailVerification(UUID userId, String email) {
        IssuedToken issued = issueToken(
                userId,
                VerificationTokenType.EMAIL_VERIFICATION,
                authProperties.getVerification().getEmailTokenTtl()
        );
        notificationDispatchPort.dispatchEmailVerification(userId, email, issued.rawToken(), issued.expiresAt());
    }

    @Transactional
    public void issueAndDispatchPasswordReset(UUID userId, String email) {
        IssuedToken issued = issueToken(
                userId,
                VerificationTokenType.PASSWORD_RESET,
                authProperties.getVerification().getPasswordResetTtl()
        );
        notificationDispatchPort.dispatchPasswordReset(userId, email, issued.rawToken(), issued.expiresAt());
    }

    @Transactional
    public UUID consumeToken(String rawToken, VerificationTokenType expectedType) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new TokenException(ErrorCode.TOKEN_INVALID, "Verification token is required");
        }

        String tokenHash = HashUtils.sha256Hex(rawToken.trim());
        VerificationTokenEntity entity = tokenRepository.findByTokenHash(tokenHash)
                .orElseThrow(() -> new TokenException(ErrorCode.TOKEN_INVALID, "Invalid verification token"));

        if (entity.getTokenType() != expectedType) {
            throw new TokenException(ErrorCode.TOKEN_INVALID, "Token type does not match requested operation");
        }
        if (entity.getConsumedAt() != null || entity.getInvalidatedAt() != null) {
            throw new TokenException(ErrorCode.TOKEN_REVOKED, "Verification token has already been used or invalidated");
        }

        Instant now = clock.instant();
        if (!entity.getExpiresAt().isAfter(now)) {
            throw new TokenException(ErrorCode.TOKEN_EXPIRED, "Verification token has expired");
        }

        int updated = tokenRepository.consumeTokenAtomically(entity.getId(), expectedType, now);
        if (updated == 0) {
            throw new TokenException(ErrorCode.TOKEN_REVOKED, "Verification token has already been used or expired");
        }
        return entity.getUserId();
    }

    private IssuedToken issueToken(UUID userId, VerificationTokenType tokenType, Duration ttl) {
        Instant now = clock.instant();
        tokenRepository.invalidateActiveTokens(userId, tokenType, now);

        String rawToken = HashUtils.generateOpaqueToken(TOKEN_BYTE_LENGTH);
        Instant expiresAt = now.plus(ttl);

        VerificationTokenEntity entity = new VerificationTokenEntity();
        entity.setId(UUID.randomUUID());
        entity.setUserId(userId);
        entity.setTokenHash(HashUtils.sha256Hex(rawToken));
        entity.setTokenType(tokenType);
        entity.setExpiresAt(expiresAt);
        entity.setCreatedAt(now);
        tokenRepository.save(entity);

        return new IssuedToken(rawToken, expiresAt);
    }

    private record IssuedToken(String rawToken, Instant expiresAt) {
    }
}
