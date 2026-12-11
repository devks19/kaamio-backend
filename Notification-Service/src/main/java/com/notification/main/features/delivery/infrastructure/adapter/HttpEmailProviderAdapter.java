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
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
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

/**
 * HTTP REST provider adapter supporting Email APIs (mode=http) and SMS APIs cleanly without blocking DB TXs.
 */
@Component
@ConditionalOnProperty(name = "app.notification.providers.email.mode", havingValue = "http")
public class HttpEmailProviderAdapter implements NotificationProviderPort {

    private static final String PROVIDER_NAME = "HTTP_EMAIL";

    private final NotificationProperties properties;
    private final ObjectMapper objectMapper;
    private volatile HttpClient httpClient;
    private final CircuitBreaker circuitBreaker;

    @Autowired
    public HttpEmailProviderAdapter(NotificationProperties properties, ObjectMapper objectMapper) {
        this(properties, objectMapper, null);
    }

    HttpEmailProviderAdapter(NotificationProperties properties, ObjectMapper objectMapper, HttpClient httpClient) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.httpClient = httpClient;
        this.circuitBreaker = CircuitBreaker.of("http-email-provider", CircuitBreakerConfig.custom()
                .failureRateThreshold(50)
                .slidingWindowSize(10)
                .minimumNumberOfCalls(3)
                .waitDurationInOpenState(Duration.ofSeconds(20))
                .build());
    }

    @Override
    public boolean supports(NotificationChannel channel) {
        return channel == NotificationChannel.EMAIL;
    }

    @Override
    public String providerName() {
        return PROVIDER_NAME;
    }

    @Override
    public ProviderSendResult send(ProviderSendCommand command) {
        long startNs = System.nanoTime();
        String apiUrl = properties.getProviders().getEmail().getApiUrl();
        if (apiUrl == null || apiUrl.isBlank()) {
            return ProviderSendResult.failure(
                    PROVIDER_NAME, FailureClassification.PERMANENT_BAD_REQUEST,
                    "PROVIDER_NOT_CONFIGURED", "app.notification.providers.email.api-url is not configured",
                    elapsedMs(startNs)
            );
        }

        try {
            String payload = objectMapper.writeValueAsString(Map.of(
                    "notificationId", command.notificationId(),
                    "reference", command.notificationReference(),
                    "from", properties.getProviders().getEmail().getFromAddress(),
                    "to", command.recipientAddress(),
                    "subject", command.subject() != null ? command.subject() : "",
                    "body", command.body()
            ));
            Duration timeout = Duration.ofMillis(Math.max(properties.getProviders().getEmail().getTimeoutMs(), 500));
            HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                    .uri(URI.create(apiUrl))
                    .timeout(timeout)
                    .header("Content-Type", "application/json")
                    .header("X-Idempotency-Key", command.notificationReference())
                    .POST(HttpRequest.BodyPublishers.ofString(payload));
            String apiKey = properties.getProviders().getEmail().getApiKey();
            if (apiKey != null && !apiKey.isBlank()) {
                reqBuilder.header("Authorization", "Bearer " + apiKey);
            }
            if (command.correlationId() != null) {
                reqBuilder.header("X-Trace-Id", command.correlationId());
            }

            HttpRequest req = reqBuilder.build();
            HttpResponse<String> response = executeProtected(req);
            return mapHttpResponse(PROVIDER_NAME, response, command.notificationReference(), startNs);
        } catch (CallNotPermittedException ex) {
            return ProviderSendResult.failure(
                    PROVIDER_NAME, FailureClassification.TRANSIENT, "CIRCUIT_OPEN",
                    "Email HTTP circuit breaker is open", elapsedMs(startNs)
            );
        } catch (HttpTimeoutException ex) {
            return ProviderSendResult.failure(
                    PROVIDER_NAME, FailureClassification.TIMEOUT, "PROVIDER_TIMEOUT",
                    "Email HTTP gateway request timed out", elapsedMs(startNs)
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
                            .connectTimeout(Duration.ofMillis(Math.max(properties.getProviders().getEmail().getTimeoutMs(), 500)))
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

    ProviderSendResult mapHttpResponse(String provider, HttpResponse<String> response, String fallbackRef, long startNs) {
        int status = response.statusCode();
        if (status >= 200 && status < 300) {
            String extRef = extractProviderRef(response.body(), fallbackRef);
            DeliveryStatus mappedStatus = status == 202 ? DeliveryStatus.ACCEPTED : DeliveryStatus.SENT;
            return ProviderSendResult.acceptedOrSent(mappedStatus, provider, extRef, elapsedMs(startNs));
        }
        if (status == 401 || status == 403) {
            return ProviderSendResult.failure(
                    provider, FailureClassification.PERMANENT_AUTH_ERROR, "PROVIDER_AUTH_FAILED",
                    "Provider authentication failed with HTTP " + status, elapsedMs(startNs)
            );
        }
        if (status == 429) {
            return ProviderSendResult.failure(
                    provider, FailureClassification.RATE_LIMITED, "PROVIDER_RATE_LIMITED",
                    "Provider rate limit exceeded (HTTP 429)", elapsedMs(startNs)
            );
        }
        if (status == 400 || status == 422) {
            return ProviderSendResult.failure(
                    provider, FailureClassification.PERMANENT_INVALID_RECIPIENT, "PROVIDER_REJECTED_PAYLOAD",
                    "Provider rejected recipient or payload (HTTP " + status + ")", elapsedMs(startNs)
            );
        }
        return ProviderSendResult.failure(
                provider, FailureClassification.TRANSIENT, "PROVIDER_HTTP_" + status,
                "Provider temporary failure HTTP " + status, elapsedMs(startNs)
        );
    }

    private String extractProviderRef(String body, String fallbackRef) {
        if (body == null || body.isBlank()) {
            return fallbackRef;
        }
        try {
            JsonNode node = objectMapper.readTree(body);
            if (node.has("messageId")) return node.get("messageId").asString();
            if (node.has("id")) return node.get("id").asString();
        } catch (Exception ignored) {
            // keep fallbackRef
        }
        return fallbackRef;
    }

    private long elapsedMs(long startNs) {
        return Math.max(0L, (System.nanoTime() - startNs) / 1_000_000L);
    }
}
