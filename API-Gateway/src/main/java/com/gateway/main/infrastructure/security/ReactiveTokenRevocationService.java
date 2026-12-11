package com.gateway.main.infrastructure.security;

import com.gateway.main.infrastructure.config.GatewayProperties;
import com.gateway.main.shared.constants.GatewayConstants;
import com.gateway.main.shared.exception.ErrorCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Clock;

/**
 * Reactive Redis check against Auth-Service token blacklist keys so revoked tokens are rejected at the edge.
 */
@Slf4j
@Service
public class ReactiveTokenRevocationService {

    private final ObjectProvider<ReactiveStringRedisTemplate> redisTemplateProvider;
    private final GatewayProperties properties;
    private final ReactiveRedisGuard redisGuard;

    public ReactiveTokenRevocationService(
            ObjectProvider<ReactiveStringRedisTemplate> redisTemplateProvider,
            GatewayProperties properties,
            Clock clock
    ) {
        this.redisTemplateProvider = redisTemplateProvider;
        this.properties = properties;
        this.redisGuard = new ReactiveRedisGuard(clock);
    }

    public Mono<Boolean> isTokenRevoked(AuthenticatedIdentity identity) {
        GatewayProperties.JwtProperties jwtProps = properties.getJwt();
        if (!jwtProps.isRevocationCheckEnabled()) {
            return Mono.just(false);
        }

        ReactiveStringRedisTemplate redis = redisTemplateProvider.getIfAvailable();
        if (redis == null || redisGuard.isCircuitOpen()) {
            return handleUnavailable(jwtProps);
        }

        String jtiKey = (identity.jti() != null && !identity.jti().isBlank())
                ? GatewayConstants.AUTH_TOKEN_BLACKLIST_PREFIX + "jti:" + identity.jti()
                : null;
        String userKey = GatewayConstants.AUTH_TOKEN_BLACKLIST_PREFIX + "user:" + identity.userId();

        Mono<Boolean> jtiCheck = jtiKey != null
                ? redis.hasKey(jtiKey).defaultIfEmpty(false)
                : Mono.just(false);

        Mono<Boolean> userCheck = redis.opsForValue().get(userKey)
                .map(raw -> {
                    try {
                        long revokedMs = Long.parseLong(raw.trim());
                        long issuedMs = identity.issuedAt() != null ? identity.issuedAt().toEpochMilli() : 0L;
                        return issuedMs <= revokedMs;
                    } catch (NumberFormatException ex) {
                        return false;
                    }
                })
                .defaultIfEmpty(false);

        return Mono.zip(jtiCheck, userCheck)
                .timeout(jwtProps.getRedisTimeout())
                .map(tuple -> {
                    redisGuard.recordSuccess();
                    return tuple.getT1() || tuple.getT2();
                })
                .onErrorResume(ex -> {
                    redisGuard.recordFailure(jwtProps.getRedisFailureBackoff());
                    log.warn("Redis token revocation lookup failed: {}", ex.getMessage());
                    return handleUnavailable(jwtProps);
                });
    }

    private Mono<Boolean> handleUnavailable(GatewayProperties.JwtProperties jwtProps) {
        if (jwtProps.isRevocationFailClosed()) {
            return Mono.error(new JwtTokenException(ErrorCode.SERVICE_UNAVAILABLE, "Token revocation service unavailable"));
        }
        return Mono.just(false);
    }
}
