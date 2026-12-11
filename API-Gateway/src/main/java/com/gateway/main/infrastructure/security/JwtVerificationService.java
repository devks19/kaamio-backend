package com.gateway.main.infrastructure.security;

import com.gateway.main.infrastructure.config.GatewayProperties;
import com.gateway.main.shared.exception.ErrorCode;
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
import java.util.UUID;

/**
 * Verifies HS256 access tokens issued by Auth-Service (signature, algorithm, issuer, optional audience, and expiry).
 */
@Service
public class JwtVerificationService {

    private final GatewayProperties properties;
    private final Clock clock;
    private final byte[] secretBytes;

    public JwtVerificationService(GatewayProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
        String secret = properties.getJwt().getSecret();
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("app.gateway.jwt.secret must be at least 32 bytes for HS256 verification");
        }
        this.secretBytes = secret.getBytes(StandardCharsets.UTF_8);
    }

    public AuthenticatedIdentity verifyAndParse(String token) {
        try {
            SignedJWT signedJwt = SignedJWT.parse(token);
            if (!JWSAlgorithm.HS256.equals(signedJwt.getHeader().getAlgorithm())) {
                throw new JwtTokenException(ErrorCode.TOKEN_INVALID, "Unsupported access token algorithm");
            }

            JWSVerifier verifier = new MACVerifier(secretBytes);
            if (!signedJwt.verify(verifier)) {
                throw new JwtTokenException(ErrorCode.TOKEN_INVALID, "Invalid access token signature");
            }

            JWTClaimsSet claims = signedJwt.getJWTClaimsSet();
            String expectedIssuer = properties.getJwt().getIssuer();
            if (expectedIssuer != null && !expectedIssuer.isBlank() && !expectedIssuer.equals(claims.getIssuer())) {
                throw new JwtTokenException(ErrorCode.TOKEN_INVALID, "Invalid access token issuer");
            }

            String expectedAudience = properties.getJwt().getAudience();
            if (expectedAudience != null && !expectedAudience.isBlank()) {
                List<String> audiences = claims.getAudience();
                if (audiences == null || !audiences.contains(expectedAudience)) {
                    throw new JwtTokenException(ErrorCode.TOKEN_INVALID, "Invalid access token audience");
                }
            }

            Date expirationTime = claims.getExpirationTime();
            Instant now = clock.instant();
            if (expirationTime == null || !expirationTime.toInstant().isAfter(now)) {
                throw new JwtTokenException(ErrorCode.TOKEN_EXPIRED, "Access token has expired");
            }

            String subject = claims.getSubject();
            if (subject == null || subject.isBlank()) {
                throw new JwtTokenException(ErrorCode.TOKEN_INVALID, "Access token missing subject");
            }

            Date issueTime = claims.getIssueTime();
            Long iatMs = claims.getLongClaim("iatMs");
            Instant issuedAt = iatMs != null
                    ? Instant.ofEpochMilli(iatMs)
                    : (issueTime != null ? issueTime.toInstant() : Instant.EPOCH);

            List<String> rawRoles = claims.getStringListClaim("roles");
            List<String> roles = rawRoles != null ? List.copyOf(rawRoles) : List.of();

            return new AuthenticatedIdentity(
                    UUID.fromString(subject),
                    claims.getStringClaim("email"),
                    claims.getJWTID(),
                    roles,
                    issuedAt,
                    expirationTime.toInstant()
            );
        } catch (JwtTokenException ex) {
            throw ex;
        } catch (ParseException | JOSEException | IllegalArgumentException ex) {
            throw new JwtTokenException(ErrorCode.TOKEN_INVALID, "Malformed or invalid access token");
        }
    }
}
