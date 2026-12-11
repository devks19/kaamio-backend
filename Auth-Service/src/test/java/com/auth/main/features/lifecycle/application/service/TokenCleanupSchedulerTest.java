package com.auth.main.features.lifecycle.application.service;

import com.auth.main.features.authentication.infrastructure.persistence.repository.JpaRefreshTokenRepository;
import com.auth.main.features.lifecycle.infrastructure.persistence.repository.JpaVerificationTokenRepository;
import com.auth.main.infrastructure.config.AuthProperties;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class TokenCleanupSchedulerTest {

    @Test
    void purgesExpiredAndSettledTokensUsingConfiguredRetentionCutoff() {
        JpaRefreshTokenRepository refreshRepo = mock(JpaRefreshTokenRepository.class);
        JpaVerificationTokenRepository verificationRepo = mock(JpaVerificationTokenRepository.class);

        AuthProperties props = new AuthProperties();
        props.getCleanup().setEnabled(true);
        props.getCleanup().setRetention(Duration.ofDays(7));

        Instant now = Instant.parse("2026-12-08T12:00:00Z");
        Instant expectedRetentionCutoff = now.minus(Duration.ofDays(7));

        when(refreshRepo.purgeExpiredOrRevokedTokens(now, expectedRetentionCutoff)).thenReturn(3);
        when(verificationRepo.purgeExpiredOrSettledTokens(now, expectedRetentionCutoff)).thenReturn(2);

        TokenCleanupScheduler scheduler = new TokenCleanupScheduler(
                refreshRepo,
                verificationRepo,
                props,
                Clock.fixed(now, ZoneOffset.UTC)
        );
        scheduler.purgeStaleTokens();

        verify(refreshRepo).purgeExpiredOrRevokedTokens(now, expectedRetentionCutoff);
        verify(verificationRepo).purgeExpiredOrSettledTokens(now, expectedRetentionCutoff);
    }

    @Test
    void skipsCleanupWhenDisabled() {
        JpaRefreshTokenRepository refreshRepo = mock(JpaRefreshTokenRepository.class);
        JpaVerificationTokenRepository verificationRepo = mock(JpaVerificationTokenRepository.class);
        AuthProperties props = new AuthProperties();
        props.getCleanup().setEnabled(false);

        TokenCleanupScheduler scheduler = new TokenCleanupScheduler(refreshRepo, verificationRepo, props, Clock.systemUTC());
        scheduler.purgeStaleTokens();

        verifyNoInteractions(refreshRepo, verificationRepo);
    }
}
