package com.core.main.infrastructure.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

@Getter
@Setter
@ConfigurationProperties(prefix = "app.core")
public class CoreProperties {

    private Clients clients = new Clients();
    private Cache cache = new Cache();
    private Order order = new Order();
    private Payment payment = new Payment();
    private Messaging messaging = new Messaging();

    @Getter
    @Setter
    public static class Clients {
        private boolean enabled = true;
        private String authServiceId = "Auth-Service";
        private String customerServiceId = "Customer-Service";
        private String employeeServiceId = "Employee-Service";
        private Duration failureBackoff = Duration.ofSeconds(15);
    }

    @Getter
    @Setter
    public static class Cache {
        private boolean redisEnabled = true;
        private Duration redisFailureBackoff = Duration.ofSeconds(15);
        private Duration catalogTtl = Duration.ofMinutes(30);
        private Duration pricingTtl = Duration.ofMinutes(15);
        private Duration providerTtl = Duration.ofMinutes(5);
        private Duration authzTtl = Duration.ofMinutes(1);
        private int jitterSeconds = 60;
        private long l1MaxSize = 10_000;
    }

    @Getter
    @Setter
    public static class Order {
        private Duration unconfirmedBookingExpiry = Duration.ofMinutes(30);
        private boolean expirySweepEnabled = true;
        private int expiryBatchSize = 50;
        private long expiryPollIntervalMs = 30_000L;
    }

    @Getter
    @Setter
    public static class Payment {
        private boolean mockEnabled = true;
        private String gatewayBaseUrl = "";
        private String gatewayApiKey = "";
        private long gatewayTimeoutMs = 5_000L;
        private boolean reconciliationEnabled = true;
        private Duration reconciliationMinAge = Duration.ofSeconds(10);
        private int reconciliationBatchSize = 50;
        private long reconciliationPollIntervalMs = 30_000L;
        private Map<String, String> webhookSecrets = new HashMap<>();
    }

    @Getter
    @Setter
    public static class Messaging {
        private boolean enabled = false;
        private String authExchange = "kaamio.auth.events";
        private String employeeExchange = "kaamio.employee.events";
        private String customerExchange = "kaamio.customer.events";
        private String coreExchange = "kaamio.core.events";
        private String coreDlxExchange = "kaamio.core.events.dlx";
        private int outboxBatchSize = 50;
        private long outboxPollIntervalMs = 5_000L;
    }
}
