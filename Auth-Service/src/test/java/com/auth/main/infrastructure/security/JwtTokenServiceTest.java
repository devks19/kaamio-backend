package com.auth.main.infrastructure.security;

import com.auth.main.infrastructure.config.AuthProperties;
import com.auth.main.shared.exception.ErrorCode;
import com.auth.main.shared.exception.TokenException;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JwtTokenServiceTest {

    private static final String TEST_SECRET = "unit-test-jwt-secret-key-with-more-than-64-characters-for-hs256-2026!";

    @Test
    void generatesAndValidatesTokenWithMillisecondPrecisionIssuedAt() {
        Instant now = Instant.parse("2026-12-08T12:00:00.456Z");
        Clock fixedClock = Clock.fixed(now, ZoneOffset.UTC);
        JwtTokenService service = new JwtTokenService(buildProperties(), fixedClock);

        UUID userId = UUID.randomUUID();
        String token = service.generateAccessToken(userId, "user@kaamio.test", List.of("ROLE_CUSTOMER"));
        JwtClaims claims = service.parseAndValidate(token);

        assertEquals(userId, claims.userId());
        assertEquals("user@kaamio.test", claims.email());
        assertEquals(List.of("ROLE_CUSTOMER"), claims.roles());
        assertEquals(now, claims.issuedAt());
        assertNotNull(claims.jti());
    }

    @Test
    void rejectsExpiredToken() {
        Instant issuedAt = Instant.parse("2026-12-08T12:00:00Z");
        JwtTokenService issuerService = new JwtTokenService(buildProperties(), Clock.fixed(issuedAt, ZoneOffset.UTC));
        String token = issuerService.generateAccessToken(UUID.randomUUID(), "user@kaamio.test", List.of("ROLE_CUSTOMER"));

        Instant afterExpiry = issuedAt.plus(Duration.ofMinutes(16));
        JwtTokenService validatorService = new JwtTokenService(buildProperties(), Clock.fixed(afterExpiry, ZoneOffset.UTC));

        TokenException ex = assertThrows(TokenException.class, () -> validatorService.parseAndValidate(token));
        assertEquals(ErrorCode.TOKEN_EXPIRED, ex.getErrorCode());
    }

    @Test
    void rejectsTamperedOrInvalidSignatureToken() {
        JwtTokenService service = new JwtTokenService(buildProperties(), Clock.systemUTC());
        String token = service.generateAccessToken(UUID.randomUUID(), "user@kaamio.test", List.of("ROLE_CUSTOMER"));
        String tampered = token.substring(0, token.length() - 4) + "abcd";

        TokenException ex = assertThrows(TokenException.class, () -> service.parseAndValidate(tampered));
        assertEquals(ErrorCode.TOKEN_INVALID, ex.getErrorCode());
    }

    private AuthProperties buildProperties() {
        AuthProperties props = new AuthProperties();
        props.getJwt().setIssuer("kaamio-auth-test");
        props.getJwt().setSecret(TEST_SECRET);
        props.getJwt().setAccessTokenTtl(Duration.ofMinutes(15));
        return props;
    }
}
