package com.core.main.features.payment.infrastructure.gateway;

import com.core.main.features.order.domain.enums.PaymentStatus;
import com.core.main.features.payment.application.port.out.PaymentGatewayPort;
import com.core.main.infrastructure.config.CoreProperties;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Map;

/**
 * Provider-independent REST HTTP payment gateway client protected by Resilience4j CircuitBreaker.
 * Never fabricates success or assumes failure on timeouts: timeouts yield REQUIRES_RECONCILIATION.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "app.core.payment.mock-enabled", havingValue = "false")
public class HttpPaymentGatewayAdapter implements PaymentGatewayPort {

    private final CoreProperties coreProperties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;
    private final CircuitBreaker circuitBreaker;

    @Autowired
    public HttpPaymentGatewayAdapter(CoreProperties coreProperties, ObjectMapper objectMapper) {
        this(
                coreProperties,
                objectMapper,
                HttpClient.newBuilder()
                        .connectTimeout(Duration.ofMillis(Math.max(coreProperties.getPayment().getGatewayTimeoutMs(), 500)))
                        .build()
        );
    }

    HttpPaymentGatewayAdapter(CoreProperties coreProperties, ObjectMapper objectMapper, HttpClient httpClient) {
        this.coreProperties = coreProperties;
        this.objectMapper = objectMapper;
        this.httpClient = httpClient;
        this.circuitBreaker = CircuitBreaker.of("payment-gateway", CircuitBreakerConfig.custom()
                .failureRateThreshold(50)
                .slidingWindowSize(10)
                .minimumNumberOfCalls(3)
                .waitDurationInOpenState(Duration.ofSeconds(15))
                .build());
    }

    @Override
    public GatewayInitiationResult initiatePayment(PaymentInitiationCommand command) {
        String baseUrl = requireGatewayUrl();
        try {
            String body = objectMapper.writeValueAsString(Map.of(
                    "paymentId", command.paymentId(),
                    "orderId", command.orderId(),
                    "reference", command.paymentReference(),
                    "provider", command.provider(),
                    "amount", command.amount(),
                    "currency", command.currency(),
                    "idempotencyKey", command.idempotencyKey() != null ? command.idempotencyKey() : ""
            ));

            HttpResponse<String> response = executeHttp(baseUrl + "/payments", "POST", body);
            if (response.statusCode() >= 200 && response.statusCode() < 300) {
                JsonNode node = objectMapper.readTree(response.body());
                String providerPaymentId = node.has("providerPaymentId") ? node.get("providerPaymentId").asString() : null;
                return new GatewayInitiationResult(false, false, providerPaymentId, PaymentStatus.PENDING, "Gateway initiated");
            }
            if (response.statusCode() == 400 || response.statusCode() == 402 || response.statusCode() == 422) {
                return new GatewayInitiationResult(false, true, null, PaymentStatus.FAILED, "Gateway declined payment");
            }
            return new GatewayInitiationResult(true, false, null, PaymentStatus.REQUIRES_RECONCILIATION,
                    "Uncertain gateway response HTTP " + response.statusCode());
        } catch (HttpTimeoutException ex) {
            log.warn("Payment gateway timed out for paymentId={}; marking REQUIRES_RECONCILIATION", command.paymentId());
            return new GatewayInitiationResult(true, false, null, PaymentStatus.REQUIRES_RECONCILIATION,
                    "Gateway timeout requires reconciliation");
        } catch (Exception ex) {
            log.warn("Payment gateway communication uncertain for paymentId={}: {}", command.paymentId(), ex.getMessage());
            return new GatewayInitiationResult(true, false, null, PaymentStatus.REQUIRES_RECONCILIATION,
                    "Gateway communication uncertain; pending reconciliation");
        }
    }

    @Override
    public GatewayStatusResult fetchPaymentStatus(String provider, String providerPaymentId) {
        String baseUrl = requireGatewayUrl();
        try {
            HttpResponse<String> response = executeHttp(baseUrl + "/payments/" + providerPaymentId, "GET", null);
            if (response.statusCode() >= 200 && response.statusCode() < 300) {
                JsonNode node = objectMapper.readTree(response.body());
                String statusStr = node.has("status") ? node.get("status").asString() : "REQUIRES_RECONCILIATION";
                return new GatewayStatusResult(false, providerPaymentId, PaymentStatus.valueOf(statusStr), "Reconciled");
            }
            return new GatewayStatusResult(true, providerPaymentId, PaymentStatus.REQUIRES_RECONCILIATION,
                    "Reconciliation pending HTTP " + response.statusCode());
        } catch (Exception ex) {
            return new GatewayStatusResult(true, providerPaymentId, PaymentStatus.REQUIRES_RECONCILIATION,
                    "Reconciliation call failed: " + ex.getMessage());
        }
    }

    @Override
    public GatewayRefundResult initiateRefund(String provider, String providerPaymentId, BigDecimal amount, String currency, String idempotencyKey) {
        String baseUrl = requireGatewayUrl();
        try {
            String body = objectMapper.writeValueAsString(Map.of(
                    "amount", amount,
                    "currency", currency,
                    "idempotencyKey", idempotencyKey != null ? idempotencyKey : ""
            ));
            HttpResponse<String> response = executeHttp(baseUrl + "/payments/" + providerPaymentId + "/refund", "POST", body);
            if (response.statusCode() >= 200 && response.statusCode() < 300) {
                JsonNode node = objectMapper.readTree(response.body());
                String ref = node.has("refundId") ? node.get("refundId").asString() : "ref-" + providerPaymentId;
                return new GatewayRefundResult(false, true, ref, "Refund accepted by gateway");
            }
            if (response.statusCode() >= 400 && response.statusCode() < 500) {
                return new GatewayRefundResult(false, false, null, "Gateway rejected refund request");
            }
            return new GatewayRefundResult(true, false, null, "Refund outcome uncertain");
        } catch (Exception ex) {
            return new GatewayRefundResult(true, false, null, "Refund timed out / uncertain: " + ex.getMessage());
        }
    }

    @Override
    public void cancelPayment(String provider, String providerPaymentId) {
        String baseUrl = coreProperties.getPayment().getGatewayBaseUrl();
        if (baseUrl == null || baseUrl.isBlank() || providerPaymentId == null) {
            return;
        }
        try {
            executeHttp(baseUrl + "/payments/" + providerPaymentId + "/cancel", "POST", "{}");
        } catch (Exception ex) {
            log.warn("Payment cancel notification failed for providerPaymentId={}: {}", providerPaymentId, ex.getMessage());
        }
    }

    private HttpResponse<String> executeHttp(String url, String method, String body) throws Exception {
        Duration timeout = Duration.ofMillis(Math.max(coreProperties.getPayment().getGatewayTimeoutMs(), 500));
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(timeout)
                .header("Content-Type", "application/json");
        String apiKey = coreProperties.getPayment().getGatewayApiKey();
        if (apiKey != null && !apiKey.isBlank()) {
            builder.header("Authorization", "Bearer " + apiKey);
        }
        if ("GET".equals(method)) {
            builder.GET();
        } else {
            builder.POST(HttpRequest.BodyPublishers.ofString(body != null ? body : "{}"));
        }
        HttpRequest req = builder.build();
        try {
            return circuitBreaker.executeCheckedSupplier(() ->
                    httpClient.send(req, HttpResponse.BodyHandlers.ofString())
            );
        } catch (Exception ex) {
            throw ex;
        } catch (Throwable t) {
            throw new RuntimeException(t);
        }
    }

    private String requireGatewayUrl() {
        String url = coreProperties.getPayment().getGatewayBaseUrl();
        if (url == null || url.isBlank()) {
            throw new IllegalStateException("app.core.payment.gateway-base-url must be configured when mock-enabled=false");
        }
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
