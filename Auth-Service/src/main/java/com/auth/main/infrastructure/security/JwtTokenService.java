package com.auth.main.infrastructure.security;

import com.auth.main.infrastructure.config.AuthProperties;
import com.auth.main.shared.exception.ErrorCode;
import com.auth.main.shared.exception.TokenException;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSSigner;
import com.nimbusds.jose.JWSVerifier;
import com.nimbusds.jose.crypto.MACSigner;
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

@Service
public class JwtTokenService {

    private final AuthProperties authProperties;
    private final Clock clock;
    private final byte[] secretBytes;

    public JwtTokenService(AuthProperties authProperties, Clock clock) {
        this.authProperties = authProperties;
        this.clock = clock;
        String secret = authProperties.getJwt().getSecret();
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("app.auth.jwt.secret must be at least 32 bytes for HS256 signing");
        }
        this.secretBytes = secret.getBytes(StandardCharsets.UTF_8);
    }

    public String generateAccessToken(UUID userId, String email, List<String> roles) {
        Instant now = clock.instant();
        Instant expiresAt = now.plus(authProperties.getJwt().getAccessTokenTtl());
        String jti = UUID.randomUUID().toString();

        JWTClaimsSet claimsSet = new JWTClaimsSet.Builder()
                .subject(userId.toString())
                .issuer(authProperties.getJwt().getIssuer())
                .jwtID(jti)
                .issueTime(Date.from(now))
                .expirationTime(Date.from(expiresAt))
                .claim("iatMs", now.toEpochMilli())
                .claim("email", email)
                .claim("roles", roles)
                .build();

        try {
            SignedJWT signedJwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claimsSet);
            JWSSigner signer = new MACSigner(secretBytes);
            signedJwt.sign(signer);
            return signedJwt.serialize();
        } catch (JOSEException ex) {
            throw new IllegalStateException("Failed to sign JWT access token", ex);
        }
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
            if (!authProperties.getJwt().getIssuer().equals(claims.getIssuer())) {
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
                    roles != null ? roles : List.of(),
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
