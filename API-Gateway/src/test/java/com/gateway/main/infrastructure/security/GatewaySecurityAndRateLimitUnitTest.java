package com.gateway.main.infrastructure.security;

import com.gateway.main.infrastructure.config.GatewayProperties;
import com.gateway.main.infrastructure.ratelimit.RateLimitPolicyResolver;
import com.gateway.main.infrastructure.ratelimit.RedisSlidingWindowRateLimiter;
import com.gateway.main.shared.exception.ErrorCode;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.HttpMethod;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GatewaySecurityAndRateLimitUnitTest {

    private static final String SECRET = "unit-test-jwt-secret-key-minimum-64-characters-long-hs256-2026!";

    @Test
    void validatesJwtSignatureIssuerAudienceAndExpiry() throws Exception {
        Instant fixedNow = Instant.parse("2026-12-09T10:00:00Z");
        Clock clock = Clock.fixed(fixedNow, ZoneOffset.UTC);

        GatewayProperties props = new GatewayProperties();
        props.getJwt().setIssuer("kaamio-auth-service");
        props.getJwt().setAudience("kaamio-platform");
        props.getJwt().setSecret(SECRET);
        JwtVerificationService service = new JwtVerificationService(props, clock);

        UUID userId = UUID.randomUUID();
        String validToken = signToken(userId, "kaamio-auth-service", List.of("kaamio-platform"),
                fixedNow.minusSeconds(10), fixedNow.plusSeconds(300), List.of("ROLE_CUSTOMER"), SECRET);

        AuthenticatedIdentity id = service.verifyAndParse(validToken);
        assertThat(id.userId()).isEqualTo(userId);
        assertThat(id.roles()).containsExactly("ROLE_CUSTOMER");
        assertThat(id.primaryRole()).isEqualTo("ROLE_CUSTOMER");

        // Wrong audience rejected
        String wrongAud = signToken(userId, "kaamio-auth-service", List.of("other-aud"),
                fixedNow.minusSeconds(10), fixedNow.plusSeconds(300), List.of("ROLE_CUSTOMER"), SECRET);
        assertThatThrownBy(() -> service.verifyAndParse(wrongAud))
                .isInstanceOf(JwtTokenException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.TOKEN_INVALID);

        // Wrong issuer rejected
        String wrongIss = signToken(userId, "evil-issuer", List.of("kaamio-platform"),
                fixedNow.minusSeconds(10), fixedNow.plusSeconds(300), List.of("ROLE_CUSTOMER"), SECRET);
        assertThatThrownBy(() -> service.verifyAndParse(wrongIss))
                .isInstanceOf(JwtTokenException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.TOKEN_INVALID);

        // Expired token rejected with TOKEN_EXPIRED
        String expired = signToken(userId, "kaamio-auth-service", List.of("kaamio-platform"),
                fixedNow.minusSeconds(600), fixedNow.minusSeconds(1), List.of("ROLE_CUSTOMER"), SECRET);
        assertThatThrownBy(() -> service.verifyAndParse(expired))
                .isInstanceOf(JwtTokenException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.TOKEN_EXPIRED);

        // Tampered signature rejected
        String badSig = signToken(userId, "kaamio-auth-service", List.of("kaamio-platform"),
                fixedNow.minusSeconds(10), fixedNow.plusSeconds(300), List.of("ROLE_CUSTOMER"),
                "different-secret-key-minimum-64-characters-long-hs256-invalid-2026!");
        assertThatThrownBy(() -> service.verifyAndParse(badSig))
                .isInstanceOf(JwtTokenException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.TOKEN_INVALID);
    }

    @Test
    void classifiesRoutesPoliciesNormalizesPathsAndHandlesRedisFailClosedVsFailOpen() {
        GatewayProperties props = new GatewayProperties();
        RouteAccessPolicy accessPolicy = new RouteAccessPolicy(props);

        assertThat(RouteAccessPolicy.normalizePath("/api/v1//services/")).isEqualTo("/api/v1/services");
        assertThat(accessPolicy.isBlockedInternalPath("/api/v1/core/actuator/env")).isTrue();
        assertThat(accessPolicy.isBlockedInternalPath("/internal/sync")).isTrue();
        assertThat(accessPolicy.isBlockedInternalPath("/actuator/gateway/routes")).isTrue();

        assertThat(accessPolicy.isPublicEndpoint(HttpMethod.POST, "/api/v1/auth/login")).isTrue();
        assertThat(accessPolicy.isPublicEndpoint(HttpMethod.GET, "/api/v1/auth/login")).isFalse();
        assertThat(accessPolicy.isPublicEndpoint(HttpMethod.POST, "/api/v1/payments/webhooks/stripe")).isTrue();
        assertThat(accessPolicy.isPublicEndpoint(HttpMethod.GET, "/api/v1/services")).isFalse();

        assertThat(accessPolicy.requiresAdminRole(HttpMethod.POST, "/api/v1/rbac/roles")).isTrue();
        assertThat(accessPolicy.requiresAdminRole(HttpMethod.GET, "/api/v1/rbac/users/123/roles")).isFalse();
        assertThat(accessPolicy.requiresAdminRole(HttpMethod.POST, "/api/v1/bookings/expire-overdue")).isTrue();

        // CORS wildcard + credentials guard
        props.getCors().setAllowCredentials(true);
        props.getCors().setAllowedOrigins(List.of("*"));
        SecurityConfig sec = new SecurityConfig(props, null, null);
        assertThatThrownBy(sec::corsConfigurationSource).isInstanceOf(IllegalStateException.class);

        // Policy resolver separation
        RateLimitPolicyResolver resolver = new RateLimitPolicyResolver(accessPolicy);
        assertThat(resolver.resolvePolicyName(HttpMethod.POST, "/api/v1/auth/password/forgot"))
                .isEqualTo(RateLimitPolicyResolver.POLICY_PASSWORD_RECOVERY);
        assertThat(resolver.resolvePolicyName(HttpMethod.POST, "/api/v1/auth/login"))
                .isEqualTo(RateLimitPolicyResolver.POLICY_AUTH);
        assertThat(resolver.resolvePolicyName(HttpMethod.GET, "/api/v1/core/services"))
                .isEqualTo(RateLimitPolicyResolver.POLICY_DISCOVERY);
        assertThat(resolver.resolvePolicyName(HttpMethod.POST, "/api/v1/core/bookings"))
                .isEqualTo(RateLimitPolicyResolver.POLICY_CUSTOMER);

        // Redis rate limiter fail-closed vs fail-open behavior
        ReactiveStringRedisTemplate failingRedis = mock(ReactiveStringRedisTemplate.class);
        when(failingRedis.execute(any(RedisScript.class), anyList(), anyList()))
                .thenReturn(Flux.error(new RuntimeException("Redis connection refused")));

        RedisSlidingWindowRateLimiter limiter = new RedisSlidingWindowRateLimiter(
                TestProvider.of(failingRedis),
                props,
                Clock.systemUTC()
        );

        StepVerifier.create(limiter.checkLimit("PASSWORD_RECOVERY", "ip:1.2.3.4",
                        GatewayProperties.RateLimitPolicy.of(5, 60, true)))
                .assertNext(d -> {
                    assertThat(d.allowed()).isFalse();
                    assertThat(d.failClosedOutage()).isTrue();
                })
                .verifyComplete();

        StepVerifier.create(limiter.checkLimit("DISCOVERY", "ip:1.2.3.4",
                        GatewayProperties.RateLimitPolicy.of(10, 60, false)))
                .assertNext(d -> {
                    assertThat(d.allowed()).isTrue();
                    assertThat(d.failClosedOutage()).isFalse();
                })
                .verifyComplete();
    }

    private String signToken(
            UUID userId,
            String issuer,
            List<String> audience,
            Instant iat,
            Instant exp,
            List<String> roles,
            String secret
    ) throws Exception {
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(userId.toString())
                .issuer(issuer)
                .audience(audience)
                .jwtID(UUID.randomUUID().toString())
                .issueTime(Date.from(iat))
                .expirationTime(Date.from(exp))
                .claim("iatMs", iat.toEpochMilli())
                .claim("roles", roles)
                .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        jwt.sign(new MACSigner(secret.getBytes(StandardCharsets.UTF_8)));
        return jwt.serialize();
    }

    private static final class TestProvider {
        static <T> org.springframework.beans.factory.ObjectProvider<T> of(T instance) {
            return new org.springframework.beans.factory.ObjectProvider<>() {
                @Override public T getObject() { return instance; }
                @Override public T getObject(Object... args) { return instance; }
                @Override public T getIfAvailable() { return instance; }
                @Override public T getIfUnique() { return instance; }
            };
        }
    }
}
