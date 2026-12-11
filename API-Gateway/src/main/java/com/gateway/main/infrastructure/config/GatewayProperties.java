package com.gateway.main.infrastructure.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Getter
@Setter
@Component("kaamioGatewayProperties")
@ConfigurationProperties(prefix = "app.gateway")
public class GatewayProperties {

    private JwtProperties jwt = new JwtProperties();
    private SecurityProperties security = new SecurityProperties();
    private CorsProperties cors = new CorsProperties();
    private RateLimitProperties rateLimit = new RateLimitProperties();
    private TimeoutProperties timeouts = new TimeoutProperties();
    private ResilienceProperties resilience = new ResilienceProperties();
    private OpenApiProperties openapi = new OpenApiProperties();

    @Getter
    @Setter
    public static class JwtProperties {
        private String issuer = "kaamio-auth-service";
        private String audience = "";
        private String secret;
        private boolean revocationCheckEnabled = true;
        private boolean revocationFailClosed = false;
        private Duration redisTimeout = Duration.ofMillis(400);
        private Duration redisFailureBackoff = Duration.ofSeconds(15);
    }

    @Getter
    @Setter
    public static class SecurityProperties {
        private List<String> adminRoles = List.of("ROLE_ADMIN", "ROLE_SUPER_ADMIN");
        private boolean trustForwardedIp = false;
        private List<String> trustedProxyCidrs = List.of("127.0.0.1", "::1");
    }

    @Getter
    @Setter
    public static class CorsProperties {
        private List<String> allowedOrigins = List.of("http://localhost:3000", "http://localhost:5173");
        private List<String> allowedMethods = List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS");
        private List<String> allowedHeaders = List.of(
                "Authorization",
                "Content-Type",
                "Accept",
                "Origin",
                "Idempotency-Key",
                "X-Trace-Id",
                "X-Correlation-Id",
                "X-Webhook-Signature"
        );
        private List<String> exposedHeaders = List.of(
                "X-Trace-Id",
                "X-Correlation-Id",
                "X-RateLimit-Limit",
                "X-RateLimit-Remaining",
                "Retry-After"
        );
        private boolean allowCredentials = true;
        private long maxAgeSeconds = 3600L;
    }

    @Getter
    @Setter
    public static class RateLimitProperties {
        private boolean enabled = true;
        private boolean redisEnabled = true;
        private Duration redisTimeout = Duration.ofMillis(300);
        private Duration redisFailureBackoff = Duration.ofSeconds(15);
        private String keyPrefix = "gw:rl:";
        private int localCacheMaxEntries = 50_000;
        private Map<String, RateLimitPolicy> policies = defaultPolicies();

        private static Map<String, RateLimitPolicy> defaultPolicies() {
            Map<String, RateLimitPolicy> map = new LinkedHashMap<>();
            map.put("PASSWORD_RECOVERY", RateLimitPolicy.of(5, 60, true));
            map.put("AUTH", RateLimitPolicy.of(20, 60, true));
            map.put("WEBHOOK", RateLimitPolicy.of(120, 60, false));
            map.put("DISCOVERY", RateLimitPolicy.of(120, 60, false));
            map.put("CUSTOMER", RateLimitPolicy.of(90, 60, false));
            map.put("ADMIN", RateLimitPolicy.of(60, 60, true));
            map.put("GENERAL", RateLimitPolicy.of(100, 60, false));
            return map;
        }
    }

    @Getter
    @Setter
    public static class RateLimitPolicy {
        private int limit = 60;
        private int windowSeconds = 60;
        private boolean failClosed = false;

        public static RateLimitPolicy of(int limit, int windowSeconds, boolean failClosed) {
            RateLimitPolicy p = new RateLimitPolicy();
            p.setLimit(limit);
            p.setWindowSeconds(windowSeconds);
            p.setFailClosed(failClosed);
            return p;
        }
    }

    @Getter
    @Setter
    public static class TimeoutProperties {
        private int connectTimeoutMs = 3000;
        private Duration responseTimeout = Duration.ofSeconds(15);
        private Duration uploadResponseTimeout = Duration.ofSeconds(60);
        private long maxRequestSizeBytes = 10L * 1024L * 1024L;
        private long maxUploadSizeBytes = 50L * 1024L * 1024L;
    }

    @Getter
    @Setter
    public static class ResilienceProperties {
        private int slidingWindowSize = 20;
        private int minimumNumberOfCalls = 10;
        private float failureRateThreshold = 50.0f;
        private float slowCallRateThreshold = 75.0f;
        private Duration slowCallDurationThreshold = Duration.ofSeconds(5);
        private Duration waitDurationInOpenState = Duration.ofSeconds(15);
        private int permittedNumberOfCallsInHalfOpenState = 5;
        private Duration timeoutDuration = Duration.ofSeconds(15);
        private int idempotentGetRetries = 1;
    }

    @Getter
    @Setter
    public static class OpenApiProperties {
        private boolean enabled = true;
        private String title = "Kaamio Platform Public API";
        private String version = "v1";
        private String description = "Unified API Gateway specification for Auth, User, Employee, Customer, Core, and Notification services";
    }
}
