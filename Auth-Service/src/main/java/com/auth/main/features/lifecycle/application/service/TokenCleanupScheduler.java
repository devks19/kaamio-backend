package com.auth.main.features.lifecycle.application.service;

import com.auth.main.features.authentication.infrastructure.persistence.repository.JpaRefreshTokenRepository;
import com.auth.main.features.lifecycle.infrastructure.persistence.repository.JpaVerificationTokenRepository;
import com.auth.main.infrastructure.config.AuthProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;

/**
 * Periodically removes expired and long-settled refresh/verification tokens
 * so token tables and indexes stay compact.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TokenCleanupScheduler {

    private final JpaRefreshTokenRepository refreshTokenRepository;
    private final JpaVerificationTokenRepository verificationTokenRepository;
    private final AuthProperties authProperties;
    private final Clock clock;

    @Scheduled(fixedDelayString = "${app.auth.cleanup.interval-ms:3600000}")
    @Transactional
    public void purgeStaleTokens() {
        if (!authProperties.getCleanup().isEnabled()) {
            return;
        }
        Instant now = clock.instant();
        Instant retentionCutoff = now.minus(authProperties.getCleanup().getRetention());
        int purgedRefresh = refreshTokenRepository.purgeExpiredOrRevokedTokens(now, retentionCutoff);
        int purgedVerification = verificationTokenRepository.purgeExpiredOrSettledTokens(now, retentionCutoff);
        if (purgedRefresh > 0 || purgedVerification > 0) {
            log.info("Purged stale auth tokens refreshTokens={} verificationTokens={}",
                    purgedRefresh, purgedVerification);
        }
    }
}
