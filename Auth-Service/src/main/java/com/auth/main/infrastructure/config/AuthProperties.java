package com.auth.main.infrastructure.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@Getter
@Setter
@ConfigurationProperties(prefix = "app.auth")
public class AuthProperties {

    private Jwt jwt = new Jwt();
    private Verification verification = new Verification();
    private Security security = new Security();
    private Cache cache = new Cache();
    private Messaging messaging = new Messaging();
    private Cleanup cleanup = new Cleanup();

    @Getter
    @Setter
    public static class Jwt {
        private String issuer = "kaamio-auth-service";
        private String secret;
        private Duration accessTokenTtl = Duration.ofMinutes(15);
        private Duration refreshTokenTtl = Duration.ofDays(7);
    }

    @Getter
    @Setter
    public static class Verification {
        private Duration emailTokenTtl = Duration.ofHours(24);
        private Duration passwordResetTtl = Duration.ofMinutes(30);
        private boolean requireEmailVerification = true;
    }

    @Getter
    @Setter
    public static class Security {
        private int maxFailedAttempts = 5;
        private Duration lockoutDuration = Duration.ofMinutes(15);
        private int loginRateLimitMaxRequests = 20;
        private Duration loginRateLimitWindow = Duration.ofMinutes(1);
        private int recoveryRateLimitMaxRequests = 5;
        private Duration recoveryRateLimitWindow = Duration.ofMinutes(15);
        private String internalServiceSecret;
    }

    @Getter
    @Setter
    public static class Cache {
        private boolean redisEnabled = true;
        private Duration redisFailureBackoff = Duration.ofSeconds(15);
        private Duration permissionTtl = Duration.ofMinutes(15);
        private int permissionJitterSeconds = 60;
        private long l1MaxSize = 10_000;
    }

    @Getter
    @Setter
    public static class Messaging {
        private boolean enabled = false;
        private String exchange = "kaamio.auth.events";
        private String dlxExchange = "kaamio.auth.events.dlx";
        private int outboxBatchSize = 50;
        private long outboxPollIntervalMs = 5000L;
    }

    @Getter
    @Setter
    public static class Cleanup {
        private boolean enabled = true;
        private long intervalMs = 3_600_000L;
        private Duration retention = Duration.ofDays(7);
    }
}
