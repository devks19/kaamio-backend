package com.employee.main.infrastructure.security;

import com.employee.main.infrastructure.config.AuthSecurityProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Enforces fail-fast startup validation when Employee Service boots under the {@code prod} profile.
 */
@Component
@RequiredArgsConstructor
public class ProductionSecurityValidator implements InitializingBean {

    private final Environment environment;
    private final AuthSecurityProperties authSecurityProperties;

    @Override
    public void afterPropertiesSet() {
        if (environment.acceptsProfiles(Profiles.of("prod"))) {
            validateProductionConfiguration();
        }
    }

    public void validateProductionConfiguration() {
        String jwtSecret = authSecurityProperties.getJwt().getSecret();
        if (jwtSecret == null || jwtSecret.isBlank()
                || jwtSecret.getBytes(StandardCharsets.UTF_8).length < 32
                || containsUnsafeSecretMarker(jwtSecret)) {
            throw new IllegalStateException(
                    "Production startup blocked: app.auth.jwt.secret must be externalized, >= 32 bytes, and not a dev/test placeholder");
        }

        String internalSecret = authSecurityProperties.getSecurity().getInternalServiceSecret();
        if (internalSecret == null || internalSecret.isBlank()
                || internalSecret.getBytes(StandardCharsets.UTF_8).length < 24
                || containsUnsafeSecretMarker(internalSecret)) {
            throw new IllegalStateException(
                    "Production startup blocked: app.auth.security.internal-service-secret must be externalized, >= 24 bytes, and not a dev/test placeholder");
        }
    }

    private static boolean containsUnsafeSecretMarker(String value) {
        String normalized = value.toLowerCase(Locale.ROOT);
        return normalized.contains("kaamio-dev")
                || normalized.contains("kaamio-internal-service-shared-secret")
                || normalized.contains("unit-test")
                || normalized.contains("test-jwt-secret")
                || normalized.contains("changeme");
    }
}
