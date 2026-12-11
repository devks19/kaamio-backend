package com.gateway.main.infrastructure.security;

import com.gateway.main.infrastructure.config.GatewayProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Enforces fail-fast startup validation when the Gateway boots under the {@code prod} profile.
 */
@Component
@RequiredArgsConstructor
public class ProductionSecurityValidator implements InitializingBean {

    private final Environment environment;
    private final GatewayProperties properties;

    @Override
    public void afterPropertiesSet() {
        if (environment.acceptsProfiles(Profiles.of("prod"))) {
            validateProductionConfiguration();
        }
    }

    public void validateProductionConfiguration() {
        String jwtSecret = properties.getJwt().getSecret();
        if (jwtSecret == null || jwtSecret.isBlank()
                || jwtSecret.getBytes(StandardCharsets.UTF_8).length < 32
                || containsUnsafeSecretMarker(jwtSecret)) {
            throw new IllegalStateException(
                    "Production startup blocked: app.gateway.jwt.secret must be externalized, >= 32 bytes, and not a dev/test placeholder");
        }
        if (properties.getCors().getAllowedOrigins() == null || properties.getCors().getAllowedOrigins().isEmpty()) {
            throw new IllegalStateException(
                    "Production startup blocked: app.gateway.cors.allowed-origins must be explicitly configured");
        }
    }

    private static boolean containsUnsafeSecretMarker(String value) {
        String normalized = value.toLowerCase(Locale.ROOT);
        return normalized.contains("kaamio-dev")
                || normalized.contains("unit-test")
                || normalized.contains("test-jwt-secret")
                || normalized.contains("changeme");
    }
}
