package com.notification.main.infrastructure.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@Getter
@Setter
@ConfigurationProperties(prefix = "app.notification")
public class NotificationProperties {

    private Clients clients = new Clients();
    private Cache cache = new Cache();
    private Providers providers = new Providers();
    private Delivery delivery = new Delivery();
    private RateLimit rateLimit = new RateLimit();
    private Messaging messaging = new Messaging();

    @Getter
    @Setter
    public static class Clients {
        private boolean enabled = true;
        private String authServiceId = "Auth-Service";
        private String userServiceId = "User-Service";
        private String employeeServiceId = "Employee-Service";
        private String customerServiceId = "Customer-Service";
        private Duration failureBackoff = Duration.ofSeconds(15);
    }

    @Getter
    @Setter
    public static class Cache {
        private boolean redisEnabled = true;
        private Duration redisFailureBackoff = Duration.ofSeconds(15);
        private Duration templateTtl = Duration.ofMinutes(30);
        private Duration preferenceTtl = Duration.ofMinutes(15);
        private Duration authzTtl = Duration.ofMinutes(1);
        private int jitterSeconds = 60;
        private long l1MaxSize = 10_000;
    }

    @Getter
    @Setter
    public static class Providers {
        private Email email = new Email();
        private Sms sms = new Sms();

        @Getter
        @Setter
        public static class Email {
            private String mode = "smtp";
            private String fromAddress = "no-reply@kaamio.local";
            private String fromName = "Kaamio Notifications";
            private String apiUrl = "";
            private String apiKey = "";
            private long timeoutMs = 5_000L;
            private int rateLimitPerMinute = 120;
        }

        @Getter
        @Setter
        public static class Sms {
            private String mode = "http";
            private String apiUrl = "";
            private String apiKey = "";
            private String senderId = "KAAMIO";
            private long timeoutMs = 5_000L;
            private int rateLimitPerMinute = 60;
        }
    }

    @Getter
    @Setter
    public static class Delivery {
        private boolean schedulerEnabled = true;
        private long pollIntervalMs = 5_000L;
        private int batchSize = 50;
        private int workerThreads = 8;
        private Duration processingTimeout = Duration.ofMinutes(5);
        private Duration defaultTtl = Duration.ofHours(24);
        private int maxAttempts = 5;
        private long initialBackoffSeconds = 15L;
        private long maxBackoffSeconds = 1800L;
        private double backoffMultiplier = 2.0;
        private double jitterRatio = 0.20;
        private int retentionDays = 90;
        private long cleanupIntervalMs = 3_600_000L;
    }

    @Getter
    @Setter
    public static class RateLimit {
        private int submitMaxPerMinute = 30;
    }

    @Getter
    @Setter
    public static class Messaging {
        private boolean enabled = false;
        private String authExchange = "kaamio.auth.events";
        private String userExchange = "kaamio.user.events";
        private String employeeExchange = "kaamio.employee.events";
        private String customerExchange = "kaamio.customer.events";
        private String coreExchange = "kaamio.core.events";
        private String dlxExchange = "kaamio.notification.dlx";
    }
}
