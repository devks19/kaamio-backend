package com.notification.main.features.delivery.infrastructure.adapter;

import com.notification.main.features.delivery.application.port.out.NotificationProviderPort;
import com.notification.main.features.notification.domain.enums.DeliveryStatus;
import com.notification.main.features.notification.domain.enums.FailureClassification;
import com.notification.main.features.notification.domain.enums.NotificationChannel;
import com.notification.main.infrastructure.config.NotificationProperties;
import com.notification.main.shared.utility.SensitiveDataRedactor;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Map;

@Component
public class HttpSmsProviderAdapter implements NotificationProviderPort {

    private static final String PROVIDER_NAME = "HTTP_SMS";

    private final NotificationProperties properties;
    private final ObjectMapper objectMapper;
    private volatile HttpClient httpClient;
    private final CircuitBreaker circuitBreaker;

    @Autowired
    public HttpSmsProviderAdapter(NotificationProperties properties, ObjectMapper objectMapper) {
        this(properties, objectMapper, null);
    }

    HttpSmsProviderAdapter(NotificationProperties properties, ObjectMapper objectMapper, HttpClient httpClient) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.httpClient = httpClient;
        this.circuitBreaker = CircuitBreaker.of("http-sms-provider", CircuitBreakerConfig.custom()
                .failureRateThreshold(50)
                .slidingWindowSize(10)
                .minimumNumberOfCalls(3)
                .waitDurationInOpenState(Duration.ofSeconds(20))
                .build());
    }

    @Override
    public boolean supports(NotificationChannel channel) {
        return channel == NotificationChannel.SMS;
    }

    @Override
    public String providerName() {
        return PROVIDER_NAME;
    }

    @Override
    public ProviderSendResult send(ProviderSendCommand command) {
        long startNs = System.nanoTime();
        String apiUrl = properties.getProviders().getSms().getApiUrl();
        if (apiUrl == null || apiUrl.isBlank()) {
            return ProviderSendResult.failure(
                    PROVIDER_NAME, FailureClassification.PERMANENT_BAD_REQUEST,
                    "PROVIDER_NOT_CONFIGURED", "app.notification.providers.sms.api-url is not configured",
                    elapsedMs(startNs)
            );
        }

        try {
            String payload = objectMapper.writeValueAsString(Map.of(
                    "notificationId", command.notificationId(),
                    "reference", command.notificationReference(),
                    "senderId", properties.getProviders().getSms().getSenderId(),
                    "to", command.recipientAddress(),
                    "message", command.body()
            ));
            Duration timeout = Duration.ofMillis(Math.max(properties.getProviders().getSms().getTimeoutMs(), 500));
            HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                    .uri(URI.create(apiUrl))
                    .timeout(timeout)
                    .header("Content-Type", "application/json")
                    .header("X-Idempotency-Key", command.notificationReference())
                    .POST(HttpRequest.BodyPublishers.ofString(payload));
            String apiKey = properties.getProviders().getSms().getApiKey();
            if (apiKey != null && !apiKey.isBlank()) {
                reqBuilder.header("Authorization", "Bearer " + apiKey);
            }
            if (command.correlationId() != null) {
                reqBuilder.header("X-Trace-Id", command.correlationId());
            }

            HttpRequest req = reqBuilder.build();
            HttpResponse<String> response = executeProtected(req);
            int status = response.statusCode();
            if (status >= 200 && status < 300) {
                String extRef = extractRef(response.body(), command.notificationReference());
                return ProviderSendResult.acceptedOrSent(
                        status == 202 ? DeliveryStatus.ACCEPTED : DeliveryStatus.SENT,
                        PROVIDER_NAME, extRef, elapsedMs(startNs)
                );
            }
            if (status == 401 || status == 403) {
                return ProviderSendResult.failure(
                        PROVIDER_NAME, FailureClassification.PERMANENT_AUTH_ERROR, "PROVIDER_AUTH_FAILED",
                        "SMS gateway authentication failed with HTTP " + status, elapsedMs(startNs)
                );
            }
            if (status == 429) {
                return ProviderSendResult.failure(
                        PROVIDER_NAME, FailureClassification.RATE_LIMITED, "PROVIDER_RATE_LIMITED",
                        "SMS gateway rate limit exceeded", elapsedMs(startNs)
                );
            }
            if (status == 400 || status == 422) {
                return ProviderSendResult.failure(
                        PROVIDER_NAME, FailureClassification.PERMANENT_INVALID_RECIPIENT, "PROVIDER_REJECTED_RECIPIENT",
                        "SMS gateway rejected recipient (HTTP " + status + ")", elapsedMs(startNs)
                );
            }
            return ProviderSendResult.failure(
                    PROVIDER_NAME, FailureClassification.TRANSIENT, "PROVIDER_HTTP_" + status,
                    "SMS gateway temporary error HTTP " + status, elapsedMs(startNs)
            );
        } catch (CallNotPermittedException ex) {
            return ProviderSendResult.failure(
                    PROVIDER_NAME, FailureClassification.TRANSIENT, "CIRCUIT_OPEN",
                    "SMS circuit breaker is open", elapsedMs(startNs)
            );
        } catch (HttpTimeoutException ex) {
            return ProviderSendResult.failure(
                    PROVIDER_NAME, FailureClassification.TIMEOUT, "PROVIDER_TIMEOUT",
                    "SMS gateway request timed out", elapsedMs(startNs)
            );
        } catch (Exception ex) {
            return ProviderSendResult.failure(
                    PROVIDER_NAME, FailureClassification.TRANSIENT, "PROVIDER_IO_ERROR",
                    SensitiveDataRedactor.sanitizeErrorMessage(ex.getMessage(), 300), elapsedMs(startNs)
            );
        }
    }

    private HttpClient getOrCreateClient() {
        HttpClient client = this.httpClient;
        if (client == null) {
            synchronized (this) {
                client = this.httpClient;
                if (client == null) {
                    client = HttpClient.newBuilder()
                            .connectTimeout(Duration.ofMillis(Math.max(properties.getProviders().getSms().getTimeoutMs(), 500)))
                            .build();
                    this.httpClient = client;
                }
            }
        }
        return client;
    }

    private HttpResponse<String> executeProtected(HttpRequest req) throws Exception {
        try {
            return circuitBreaker.executeCheckedSupplier(() ->
                    getOrCreateClient().send(req, HttpResponse.BodyHandlers.ofString())
            );
        } catch (Exception ex) {
            throw ex;
        } catch (Throwable t) {
            throw new RuntimeException(t);
        }
    }

    private String extractRef(String body, String fallback) {
        if (body == null || body.isBlank()) return fallback;
        try {
            JsonNode node = objectMapper.readTree(body);
            if (node.has("messageId")) return node.get("messageId").asString();
            if (node.has("sid")) return node.get("sid").asString();
        } catch (Exception ignored) {
            // fallback
        }
        return fallback;
    }

    private long elapsedMs(long startNs) {
        return Math.max(0L, (System.nanoTime() - startNs) / 1_000_000L);
    }
}
