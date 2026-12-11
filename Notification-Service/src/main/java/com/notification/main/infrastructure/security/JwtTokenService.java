package com.notification.main.infrastructure.security;

import com.notification.main.infrastructure.config.AuthSecurityProperties;
import com.notification.main.shared.exception.ErrorCode;
import com.notification.main.shared.exception.TokenException;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSVerifier;
import com.nimbusds.jose.crypto.MACVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.text.ParseException;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class JwtTokenService {

    private final AuthSecurityProperties authSecurityProperties;
    private final Clock clock;
    private final byte[] secretBytes;

    public JwtTokenService(AuthSecurityProperties authSecurityProperties, Clock clock) {
        this.authSecurityProperties = authSecurityProperties;
        this.clock = clock;
        String secret = authSecurityProperties.getJwt().getSecret();
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("app.auth.jwt.secret must be at least 32 bytes for HS256 verification");
        }
        this.secretBytes = secret.getBytes(StandardCharsets.UTF_8);
    }

    public JwtClaims parseAndValidate(String token) {
        try {
            SignedJWT signedJwt = SignedJWT.parse(token);
            if (!JWSAlgorithm.HS256.equals(signedJwt.getHeader().getAlgorithm())) {
                throw new TokenException(ErrorCode.TOKEN_INVALID, "Unsupported access token signing algorithm");
            }
            JWSVerifier verifier = new MACVerifier(secretBytes);
            if (!signedJwt.verify(verifier)) {
                throw new TokenException(ErrorCode.TOKEN_INVALID, "Invalid access token signature");
            }
            JWTClaimsSet claims = signedJwt.getJWTClaimsSet();
            if (!authSecurityProperties.getJwt().getIssuer().equals(claims.getIssuer())) {
                throw new TokenException(ErrorCode.TOKEN_INVALID, "Invalid access token issuer");
            }
            Date expirationTime = claims.getExpirationTime();
            Instant now = clock.instant();
            if (expirationTime == null || !expirationTime.toInstant().isAfter(now)) {
                throw new TokenException(ErrorCode.TOKEN_EXPIRED, "Access token has expired");
            }
            Date issueTime = claims.getIssueTime();
            Long iatMs = claims.getLongClaim("iatMs");
            Instant issuedAt = iatMs != null
                    ? Instant.ofEpochMilli(iatMs)
                    : (issueTime != null ? issueTime.toInstant() : Instant.EPOCH);
            List<String> roles = claims.getStringListClaim("roles");

            return new JwtClaims(
                    UUID.fromString(claims.getSubject()),
                    claims.getJWTID(),
                    claims.getStringClaim("email"),
                    roles != null ? Set.copyOf(roles) : Set.of(),
                    issuedAt,
                    expirationTime.toInstant()
            );
        } catch (TokenException ex) {
            throw ex;
        } catch (ParseException | JOSEException | IllegalArgumentException ex) {
            throw new TokenException(ErrorCode.TOKEN_INVALID, "Malformed or invalid access token");
        }
    }
}
