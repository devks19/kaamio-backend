package com.auth.main.features.authentication.application.service;

import com.auth.main.features.authentication.domain.enums.TokenRevocationReason;
import com.auth.main.features.authentication.infrastructure.persistence.repository.JpaAuthUserRepository;
import com.auth.main.features.authentication.infrastructure.persistence.repository.JpaRefreshTokenRepository;
import com.auth.main.infrastructure.config.AuthProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * Isolated REQUIRES_NEW transaction boundary so security state updates
 * (brute-force attempt tracking, token reuse family revocation) persist even
 * when the outer authentication call throws an exception.
 */
@Service
@RequiredArgsConstructor
public class SecurityAuditTransactionHelper {

    private final JpaAuthUserRepository userRepository;
    private final JpaRefreshTokenRepository refreshTokenRepository;
    private final AuthProperties authProperties;
    private final Clock clock;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordFailedLogin(UUID userId) {
        Instant now = clock.instant();
        Instant lockUntil = now.plus(authProperties.getSecurity().getLockoutDuration());
        userRepository.recordFailedLoginAttempt(
                userId,
                authProperties.getSecurity().getMaxFailedAttempts(),
                lockUntil,
                now
        );
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void revokeTokenFamilyOnReuse(UUID familyId) {
        refreshTokenRepository.revokeFamily(familyId, clock.instant(), TokenRevocationReason.TOKEN_REUSE_DETECTED);
    }
}
