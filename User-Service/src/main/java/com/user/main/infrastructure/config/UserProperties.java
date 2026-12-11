package com.user.main.infrastructure.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@Getter
@Setter
@ConfigurationProperties(prefix = "app.user")
public class UserProperties {

    private AuthClient authClient = new AuthClient();
    private Cache cache = new Cache();
    private Messaging messaging = new Messaging();

    @Getter
    @Setter
    public static class AuthClient {
        private boolean enabled = true;
        private String serviceId = "Auth-Service";
        private Duration failureBackoff = Duration.ofSeconds(15);
    }

    @Getter
    @Setter
    public static class Cache {
        private boolean redisEnabled = true;
        private Duration redisFailureBackoff = Duration.ofSeconds(15);
        private Duration profileTtl = Duration.ofMinutes(10);
        private Duration preferencesTtl = Duration.ofMinutes(15);
        private Duration authzTtl = Duration.ofMinutes(1);
        private int jitterSeconds = 60;
        private long l1MaxSize = 10_000;
    }

    @Getter
    @Setter
    public static class Messaging {
        private boolean enabled = false;
        private String authExchange = "kaamio.auth.events";
        private String userExchange = "kaamio.user.events";
        private String userDlxExchange = "kaamio.user.events.dlx";
        private int outboxBatchSize = 50;
        private long outboxPollIntervalMs = 5000L;
    }
}
