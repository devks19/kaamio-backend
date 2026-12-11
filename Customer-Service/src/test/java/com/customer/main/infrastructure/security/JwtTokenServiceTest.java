package com.customer.main.infrastructure.security;

import com.customer.main.infrastructure.config.AuthSecurityProperties;
import com.customer.main.shared.exception.ErrorCode;
import com.customer.main.shared.exception.TokenException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtTokenServiceTest {

    private static final String SECRET = "test-jwt-secret-key-minimum-64-characters-long-for-hs256-signing-2026!";
    private static final Instant FIXED_NOW = Instant.parse("2026-12-09T10:00:00Z");

    private JwtTokenService jwtTokenService;

    @BeforeEach
    void setUp() {
        AuthSecurityProperties props = new AuthSecurityProperties();
        props.getJwt().setIssuer("kaamio-auth-service-test");
        props.getJwt().setSecret(SECRET);
        jwtTokenService = new JwtTokenService(props, Clock.fixed(FIXED_NOW, ZoneOffset.UTC));
    }

    @Test
    void parsesValidTokenClaims() throws Exception {
        UUID userId = UUID.randomUUID();
        String token = signToken(SECRET, "kaamio-auth-service-test", userId, FIXED_NOW.plusSeconds(300));

        com.customer.main.infrastructure.security.JwtClaims claims = jwtTokenService.parseAndValidate(token);
        assertThat(claims.userId()).isEqualTo(userId);
        assertThat(claims.email()).isEqualTo("cust@kaamio.test");
        assertThat(claims.roles()).containsExactly("ROLE_USER");
    }

    @Test
    void rejectsExpiredInvalidIssuerAndWrongSignatureTokens() throws Exception {
        UUID userId = UUID.randomUUID();
        String expired = signToken(SECRET, "kaamio-auth-service-test", userId, FIXED_NOW.minusSeconds(10));
        String wrongIssuer = signToken(SECRET, "other-issuer", userId, FIXED_NOW.plusSeconds(300));
        String wrongSig = signToken("different-secret-key-with-more-than-sixty-four-characters-for-tests-!!", "kaamio-auth-service-test", userId, FIXED_NOW.plusSeconds(300));

        assertThatThrownBy(() -> jwtTokenService.parseAndValidate(expired))
                .isInstanceOf(TokenException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.TOKEN_EXPIRED);

        assertThatThrownBy(() -> jwtTokenService.parseAndValidate(wrongIssuer))
                .isInstanceOf(TokenException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.TOKEN_INVALID);

        assertThatThrownBy(() -> jwtTokenService.parseAndValidate(wrongSig))
                .isInstanceOf(TokenException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.TOKEN_INVALID);
    }

    private String signToken(String secret, String issuer, UUID userId, Instant exp) throws Exception {
        JWTClaimsSet claimsSet = new JWTClaimsSet.Builder()
                .subject(userId.toString())
                .issuer(issuer)
                .jwtID(UUID.randomUUID().toString())
                .issueTime(Date.from(FIXED_NOW))
                .claim("iatMs", FIXED_NOW.toEpochMilli())
                .claim("email", "cust@kaamio.test")
                .claim("roles", List.of("ROLE_USER"))
                .expirationTime(Date.from(exp))
                .build();

        SignedJWT signed = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claimsSet);
        signed.sign(new MACSigner(secret.getBytes(StandardCharsets.UTF_8)));
        return signed.serialize();
    }
}
