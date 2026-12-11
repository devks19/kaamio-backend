package com.employee.main.infrastructure.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@Getter
@Setter
@ConfigurationProperties(prefix = "app.employee")
public class EmployeeProperties {

    private Clients clients = new Clients();
    private Cache cache = new Cache();
    private Storage storage = new Storage();
    private Messaging messaging = new Messaging();

    @Getter
    @Setter
    public static class Clients {
        private boolean enabled = true;
        private String authServiceId = "Auth-Service";
        private String userServiceId = "User-Service";
        private Duration failureBackoff = Duration.ofSeconds(15);
    }

    @Getter
    @Setter
    public static class Cache {
        private boolean redisEnabled = true;
        private Duration redisFailureBackoff = Duration.ofSeconds(15);
        private Duration catalogTtl = Duration.ofMinutes(30);
        private Duration summaryTtl = Duration.ofMinutes(10);
        private Duration authzTtl = Duration.ofMinutes(1);
        private int jitterSeconds = 60;
        private long l1MaxSize = 10_000;
    }

    @Getter
    @Setter
    public static class Storage {
        private boolean s3Enabled = false;
        private String bucket = "kaamio-employee-documents";
        private String region = "us-east-1";
        private String endpoint = "";
        private Duration presignedUploadTtl = Duration.ofMinutes(10);
        private Duration presignedDownloadTtl = Duration.ofMinutes(5);
        private long maxDocumentBytes = 10 * 1024 * 1024L;
        private long maxPhotoBytes = 5 * 1024 * 1024L;
        private long cleanupIntervalMs = 900_000L;
    }

    @Getter
    @Setter
    public static class Messaging {
        private boolean enabled = false;
        private String authExchange = "kaamio.auth.events";
        private String userExchange = "kaamio.user.events";
        private String employeeExchange = "kaamio.employee.events";
        private String employeeDlxExchange = "kaamio.employee.events.dlx";
        private int outboxBatchSize = 50;
        private long outboxPollIntervalMs = 5_000L;
    }
}
