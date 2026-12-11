package com.user.main.infrastructure.security;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.user.main.infrastructure.config.AuthSecurityProperties;
import com.user.main.shared.exception.ErrorCode;
import com.user.main.shared.exception.TokenException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JwtTokenServiceTest {

    private static final String SECRET = "test-jwt-secret-key-minimum-64-characters-long-for-hs256-signing-2026!";

    @Test
    void validatesSignedTokenAndRejectsExpiredOrTampered() throws Exception {
        Instant now = Instant.parse("2026-12-08T12:00:00.250Z");
        AuthSecurityProperties props = new AuthSecurityProperties();
        props.getJwt().setIssuer("kaamio-auth-service-test");
        props.getJwt().setSecret(SECRET);

        JwtTokenService service = new JwtTokenService(props, Clock.fixed(now, ZoneOffset.UTC));
        UUID userId = UUID.randomUUID();
        String jwt = signToken("kaamio-auth-service-test", userId, now, now.plusSeconds(600));

        JwtClaims claims = service.parseAndValidate(jwt);
        assertEquals(userId, claims.userId());
        assertEquals(now, claims.issuedAt());
        assertEquals(List.of("ROLE_CUSTOMER"), claims.roles());

        // Expired token
        String expiredJwt = signToken("kaamio-auth-service-test", userId, now.minusSeconds(1200), now.minusSeconds(60));
        TokenException expEx = assertThrows(TokenException.class, () -> service.parseAndValidate(expiredJwt));
        assertEquals(ErrorCode.TOKEN_EXPIRED, expEx.getErrorCode());

        // Wrong issuer
        String wrongIssuer = signToken("other-issuer", userId, now, now.plusSeconds(600));
        TokenException issEx = assertThrows(TokenException.class, () -> service.parseAndValidate(wrongIssuer));
        assertEquals(ErrorCode.TOKEN_INVALID, issEx.getErrorCode());

        // Tampered signature
        String tampered = jwt.substring(0, jwt.length() - 4) + "xxxx";
        TokenException sigEx = assertThrows(TokenException.class, () -> service.parseAndValidate(tampered));
        assertEquals(ErrorCode.TOKEN_INVALID, sigEx.getErrorCode());
    }

    private String signToken(String issuer, UUID userId, Instant iat, Instant exp) throws Exception {
        JWTClaimsSet set = new JWTClaimsSet.Builder()
                .subject(userId.toString())
                .issuer(issuer)
                .jwtID(UUID.randomUUID().toString())
                .issueTime(Date.from(iat))
                .expirationTime(Date.from(exp))
                .claim("iatMs", iat.toEpochMilli())
                .claim("email", "alice@kaamio.test")
                .claim("roles", List.of("ROLE_CUSTOMER"))
                .build();
        SignedJWT signed = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), set);
        signed.sign(new MACSigner(SECRET.getBytes(StandardCharsets.UTF_8)));
        return signed.serialize();
    }
}
