package com.gateway.main;

import com.gateway.main.infrastructure.security.ReactiveTokenRevocationService;
import com.gateway.main.shared.constants.GatewayConstants;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.springframework.cloud.circuitbreaker.resilience4j.ReactiveResilience4JCircuitBreakerFactory;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.cloud.client.DefaultServiceInstance;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.cloud.client.discovery.ReactiveDiscoveryClient;
import org.springframework.cloud.gateway.config.HttpClientProperties;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.cloud.gateway.filter.NettyRoutingFilter;
import org.springframework.cloud.gateway.filter.headers.HttpHeadersFilter;
import org.springframework.cloud.gateway.support.ServerWebExchangeUtils;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.netty.http.client.HttpClient;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.MOCK,
        properties = "spring.main.allow-bean-definition-overriding=true"
)
@ActiveProfiles("test")
class GatewayRoutingAndHardeningIntegrationTest {

    private static final AtomicBoolean forceCoreTimeout = new AtomicBoolean(false);
    private static final AtomicBoolean forceCore503 = new AtomicBoolean(false);
    private static final AtomicBoolean forceCore400Domain = new AtomicBoolean(false);
    private static final AtomicBoolean allowUserServiceInstance = new AtomicBoolean(true);
    private static final AtomicInteger retryGetCounter = new AtomicInteger(0);
    private static final AtomicInteger postPaymentCounter = new AtomicInteger(0);

    @Autowired
    private ApplicationContext context;

    @Value("${app.gateway.jwt.secret}")
    private String jwtSecret;

    @Value("${app.gateway.jwt.issuer}")
    private String jwtIssuer;

    @Autowired
    private ReactiveResilience4JCircuitBreakerFactory circuitBreakerFactory;

    @MockitoBean
    private ReactiveTokenRevocationService revocationService;

    private WebTestClient webTestClient;

    @BeforeEach
    void setUp() {
        this.webTestClient = WebTestClient.bindToApplicationContext(context)
                .configureClient()
                .baseUrl("http://api.kaamio.test:8080")
                .responseTimeout(Duration.ofSeconds(10))
                .build();
        forceCoreTimeout.set(false);
        forceCore503.set(false);
        forceCore400Domain.set(false);
        allowUserServiceInstance.set(true);
        retryGetCounter.set(0);
        postPaymentCounter.set(0);
        circuitBreakerFactory.getCircuitBreakerRegistry().getAllCircuitBreakers().forEach(CircuitBreaker::reset);
        when(revocationService.isTokenRevoked(any())).thenReturn(Mono.just(false));
    }

    @Test
    void verifiesRoutesRewriteQueryParamsSpoofPreventionSecurityCorsOpenApiAndUploads() throws Exception {
        UUID customerId = UUID.randomUUID();
        UUID adminId = UUID.randomUUID();
        String customerToken = createToken(customerId, List.of("ROLE_CUSTOMER"), Duration.ofMinutes(10));
        String adminToken = createToken(adminId, List.of("ROLE_ADMIN"), Duration.ofMinutes(10));
        String expiredToken = createToken(customerId, List.of("ROLE_CUSTOMER"), Duration.ofMinutes(-5));

        // 1. CORS preflight
        webTestClient.options()
                .uri("/api/v1/core/services")
                .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "Authorization")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:3000")
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true");

        // 2. Public Auth route forwards to Auth-Service (port 18082) without JWT AND strips spoofed headers
        webTestClient.post()
                .uri("/api/v1/auth/login")
                .header("X-User-Id", "spoofed-id")
                .header("X-User-Role", "ROLE_SUPER_ADMIN")
                .header(GatewayConstants.HEADER_INTERNAL_SECRET, "evil-secret")
                .header(GatewayConstants.HEADER_TRACE_ID, "trace-public-1")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"email\":\"user@example.com\"}")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(GatewayConstants.HEADER_TRACE_ID, "trace-public-1")
                .expectBody()
                .jsonPath("$.servicePort").isEqualTo(18082)
                .jsonPath("$.path").isEqualTo("/api/v1/auth/login")
                .jsonPath("$.userId").isEqualTo("")
                .jsonPath("$.userRole").isEqualTo("")
                .jsonPath("$.hasInternalSecret").isEqualTo(false)
                .jsonPath("$.traceId").isEqualTo("trace-public-1");

        // 3. Public Payment webhook routes cleanly through /api/v1/core/payments/webhooks/** -> Core-Service (18083)
        webTestClient.post()
                .uri("/api/v1/core/payments/webhooks/stripe")
                .header("X-Webhook-Signature", "sig-hmac-123")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"event\":\"charge.succeeded\"}")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.servicePort").isEqualTo(18083)
                .jsonPath("$.path").isEqualTo("/api/v1/payments/webhooks/stripe");

        // 4. Protected routes reject missing / invalid / expired / revoked tokens with ApiResponse
        webTestClient.get().uri("/api/v1/users/me")
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody()
                .jsonPath("$.isError").isEqualTo(true)
                .jsonPath("$.metadata.errorCode").isEqualTo("GATEWAY_UNAUTHORIZED");

        webTestClient.get().uri("/api/v1/users/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer invalid.jwt.token")
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody()
                .jsonPath("$.metadata.errorCode").isEqualTo("GATEWAY_TOKEN_INVALID");

        webTestClient.get().uri("/api/v1/users/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + expiredToken)
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody()
                .jsonPath("$.metadata.errorCode").isEqualTo("GATEWAY_TOKEN_EXPIRED");

        when(revocationService.isTokenRevoked(any())).thenReturn(Mono.just(true));
        webTestClient.get().uri("/api/v1/users/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody()
                .jsonPath("$.metadata.errorCode").isEqualTo("GATEWAY_TOKEN_REVOKED");
        when(revocationService.isTokenRevoked(any())).thenReturn(Mono.just(false));

        // 5. Blocked internal/actuator endpoints always 403 even for admin
        webTestClient.get().uri("/api/v1/core/actuator/env")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .exchange()
                .expectStatus().isForbidden()
                .expectBody()
                .jsonPath("$.metadata.errorCode").isEqualTo("GATEWAY_FORBIDDEN");

        // 6. Admin role enforcement vs authenticated identity propagation + spoof header overwrite
        webTestClient.post().uri("/api/v1/rbac/roles")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                .contentType(MediaType.APPLICATION_JSON).bodyValue("{}")
                .exchange()
                .expectStatus().isForbidden()
                .expectBody()
                .jsonPath("$.metadata.errorCode").isEqualTo("GATEWAY_FORBIDDEN");

        webTestClient.post().uri("/api/v1/rbac/roles")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON).bodyValue("{}")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.servicePort").isEqualTo(18082)
                .jsonPath("$.userId").isEqualTo(adminId.toString())
                .jsonPath("$.userRole").isEqualTo("ROLE_ADMIN");

        // 7. All 6 service routes forward to exact service ports + path normalization + query param preservation + rewrite
        webTestClient.get().uri("/api/v1//users/me/")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                .header("X-User-Id", "spoofed-other-user")
                .header(GatewayConstants.HEADER_INTERNAL_SECRET, "forged-secret")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.servicePort").isEqualTo(18087)
                .jsonPath("$.path").isEqualTo("/api/v1/users/me")
                .jsonPath("$.userId").isEqualTo(customerId.toString())
                .jsonPath("$.userRole").isEqualTo("ROLE_CUSTOMER")
                .jsonPath("$.hasInternalSecret").isEqualTo(false);

        webTestClient.get().uri("/api/v1/core/services?activeOnly=true&page=0")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.servicePort").isEqualTo(18083)
                .jsonPath("$.path").isEqualTo("/api/v1/services")
                .jsonPath("$.query").isEqualTo("activeOnly=true&page=0");

        webTestClient.get().uri("/api/v1/customers/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.servicePort").isEqualTo(18081)
                .jsonPath("$.path").isEqualTo("/api/v1/customers/me");

        webTestClient.get().uri("/api/v1/employees/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.servicePort").isEqualTo(18084)
                .jsonPath("$.path").isEqualTo("/api/v1/employees/me");

        webTestClient.get().uri("/api/v1/notifications")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                .header(GatewayConstants.HEADER_CORRELATION_ID, "corr-check-99")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(GatewayConstants.HEADER_CORRELATION_ID, "corr-check-99")
                .expectBody()
                .jsonPath("$.servicePort").isEqualTo(18086)
                .jsonPath("$.path").isEqualTo("/api/v1/notifications")
                .jsonPath("$.correlationId").isEqualTo("corr-check-99");

        // Remaining direct resource routes & upload-url initiation
        webTestClient.get().uri("/api/v1/accounts/" + customerId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                .exchange().expectStatus().isOk().expectBody().jsonPath("$.servicePort").isEqualTo(18082);
        webTestClient.get().uri("/api/v1/departments")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .exchange().expectStatus().isOk().expectBody().jsonPath("$.servicePort").isEqualTo(18084);
        webTestClient.get().uri("/api/v1/designations")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .exchange().expectStatus().isOk().expectBody().jsonPath("$.servicePort").isEqualTo(18084);
        webTestClient.get().uri("/api/v1/services?activeOnly=true")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                .exchange().expectStatus().isOk().expectBody().jsonPath("$.servicePort").isEqualTo(18083);
        webTestClient.get().uri("/api/v1/bookings")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                .exchange().expectStatus().isOk().expectBody().jsonPath("$.servicePort").isEqualTo(18083);
        webTestClient.get().uri("/api/v1/templates")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .exchange().expectStatus().isOk().expectBody().jsonPath("$.servicePort").isEqualTo(18086);
        webTestClient.get().uri("/api/v1/notification-preferences/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                .exchange().expectStatus().isOk().expectBody().jsonPath("$.servicePort").isEqualTo(18086);
        webTestClient.post().uri("/api/v1/employees/" + customerId + "/documents/upload-url")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON).bodyValue("{\"documentType\":\"ID_PROOF\"}")
                .exchange().expectStatus().isOk().expectBody().jsonPath("$.servicePort").isEqualTo(18084);

        // 8. Payload size enforcement: standard route > 1MB rejected (413), document upload > 1MB streamed (200)
        byte[] largePayload = new byte[1_500_000];
        webTestClient.post().uri("/api/v1/customers")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .bodyValue(largePayload)
                .exchange()
                .expectStatus().isEqualTo(413)
                .expectBody()
                .jsonPath("$.metadata.errorCode").isEqualTo("GATEWAY_PAYLOAD_TOO_LARGE");

        UUID empId = UUID.randomUUID();
        webTestClient.post().uri("/api/v1/employees/" + empId + "/documents")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .bodyValue(largePayload)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.servicePort").isEqualTo(18084)
                .jsonPath("$.bodyLength").isEqualTo(1_500_000);

        // 9. Unknown route returns 404 ApiResponse & OpenAPI discovery strips internal paths
        webTestClient.get().uri("/api/v1/nonexistent-resource")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                .exchange()
                .expectStatus().isNotFound()
                .expectBody()
                .jsonPath("$.metadata.errorCode").isEqualTo("GATEWAY_ROUTE_NOT_FOUND");

        webTestClient.get().uri("/v3/api-docs")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.openapi").isEqualTo("3.0.3")
                .jsonPath("$.servers[0].url").isEqualTo("/");

        webTestClient.get().uri("/v3/api-docs/core-service")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.servers[0].url").isEqualTo("/")
                .jsonPath("$.paths['/api/v1/services']").exists()
                .jsonPath("$.paths['/actuator/health']").doesNotExist()
                .jsonPath("$.paths['/internal/sync']").doesNotExist();
    }

    @Test
    void enforcesRateLimitsTimeoutsIdempotentGetRetriesCircuitBreakerIsolationAndGenuineErrors() throws Exception {
        String customerToken = createToken(UUID.randomUUID(), List.of("ROLE_CUSTOMER"), Duration.ofMinutes(10));

        // 1. Genuine downstream 400 error is NOT masked by Circuit Breaker fallback
        forceCore400Domain.set(true);
        webTestClient.post().uri("/api/v1/core/bookings/domain-bad")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                .contentType(MediaType.APPLICATION_JSON).bodyValue("{}")
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.metadata.errorCode").isEqualTo("CORE_VALIDATION_ERROR");
        forceCore400Domain.set(false);

        // 2. Idempotent GET retries on 503 and succeeds on attempt 2; non-idempotent POST never retried blindly
        webTestClient.get().uri("/api/v1/core/retry-once")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.recoveredAfterGetRetry").isEqualTo(true);
        assertThat(retryGetCounter.get()).isEqualTo(2);

        webTestClient.post().uri("/api/v1/core/payments/nonidempotent-post")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                .exchange()
                .expectStatus().isEqualTo(503);
        assertThat(postPaymentCounter.get()).isEqualTo(1);

        // 3. Downstream timeout returns 504 GATEWAY_TIMEOUT
        forceCoreTimeout.set(true);
        webTestClient.get().uri("/api/v1/core/bookings/slow")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                .exchange()
                .expectStatus().isEqualTo(504)
                .expectBody()
                .jsonPath("$.metadata.errorCode").isEqualTo("GATEWAY_TIMEOUT");
        forceCoreTimeout.set(false);

        // 4. Repeated 503s trip Core-Service circuit breaker cleanly while unrelated Customer-Service route stays healthy
        forceCore503.set(true);
        for (int i = 0; i < 6; i++) {
            webTestClient.post().uri("/api/v1/core/bookings/cb-down")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                    .exchange()
                    .expectStatus().isEqualTo(503)
                    .expectBody()
                    .jsonPath("$.metadata.errorCode").isEqualTo("SERVICE_UNAVAILABLE");
        }
        webTestClient.get().uri("/api/v1/customers/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.servicePort").isEqualTo(18081)
                .jsonPath("$.path").isEqualTo("/api/v1/customers/me");
        forceCore503.set(false);

        // 5. Missing Eureka service returns 503 ApiResponse cleanly (no stack trace)
        allowUserServiceInstance.set(false);
        webTestClient.get().uri("/api/v1/users/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                .exchange()
                .expectStatus().isEqualTo(503)
                .expectBody()
                .jsonPath("$.metadata.errorCode").isEqualTo("SERVICE_UNAVAILABLE");
        allowUserServiceInstance.set(true);

        // 6. Rate limiting triggers 429 on PASSWORD_RECOVERY after limit=3
        for (int i = 0; i < 3; i++) {
            webTestClient.post().uri("/api/v1/auth/password/forgot")
                    .contentType(MediaType.APPLICATION_JSON).bodyValue("{\"email\":\"a@b.com\"}")
                    .exchange()
                    .expectStatus().isOk();
        }
        webTestClient.post().uri("/api/v1/auth/password/forgot")
                .contentType(MediaType.APPLICATION_JSON).bodyValue("{\"email\":\"a@b.com\"}")
                .exchange()
                .expectStatus().isEqualTo(429)
                .expectHeader().exists(GatewayConstants.HEADER_RETRY_AFTER)
                .expectBody()
                .jsonPath("$.metadata.errorCode").isEqualTo("GATEWAY_RATE_LIMIT_EXCEEDED");

        // 7. Actuator metrics enforce auth/admin role and prometheus endpoint exposes gateway + resilience metrics
        String adminToken = createToken(UUID.randomUUID(), List.of("ROLE_ADMIN"), Duration.ofMinutes(10));
        webTestClient.get().uri("/actuator/metrics/kaamio.gateway.requests")
                .exchange()
                .expectStatus().isUnauthorized();
        webTestClient.get().uri("/actuator/metrics/kaamio.gateway.requests")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                .exchange()
                .expectStatus().isForbidden();
        webTestClient.get().uri("/actuator/metrics/kaamio.gateway.requests")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .exchange()
                .expectStatus().isOk();
        webTestClient.get().uri("/actuator/prometheus")
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class)
                .value(body -> assertThat(body)
                        .contains("kaamio_gateway_requests_total")
                        .contains("kaamio_gateway_ratelimit_rejections_total")
                        .contains("resilience4j_circuitbreaker"));
    }

    private String createToken(UUID userId, List<String> roles, Duration ttl) throws Exception {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(userId.toString())
                .issuer(jwtIssuer)
                .jwtID(UUID.randomUUID().toString())
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plus(ttl)))
                .claim("iatMs", now.toEpochMilli())
                .claim("email", "actor@kaamio.test")
                .claim("roles", roles)
                .build();
        SignedJWT signed = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        signed.sign(new MACSigner(jwtSecret.getBytes(StandardCharsets.UTF_8)));
        return signed.serialize();
    }

    @TestConfiguration
    static class TestGatewayTransportConfiguration {

        @Bean
        ReactiveDiscoveryClient mockReactiveDiscoveryClient() {
            return new ReactiveDiscoveryClient() {
                @Override
                public String description() {
                    return "Test Reactive DiscoveryClient";
                }

                @Override
                public Flux<ServiceInstance> getInstances(String serviceId) {
                    return Flux.fromIterable(resolveInstances(serviceId));
                }

                @Override
                public Flux<String> getServices() {
                    return Flux.just("Auth-Service", "User-Service", "Employee-Service",
                            "Customer-Service", "Core-Service", "Notification-Service");
                }
            };
        }

        @Bean
        DiscoveryClient mockDiscoveryClient() {
            return new DiscoveryClient() {
                @Override
                public String description() {
                    return "Test Static DiscoveryClient";
                }

                @Override
                public List<ServiceInstance> getInstances(String serviceId) {
                    return resolveInstances(serviceId);
                }

                @Override
                public List<String> getServices() {
                    return List.of("Auth-Service", "User-Service", "Employee-Service",
                            "Customer-Service", "Core-Service", "Notification-Service");
                }
            };
        }

        private static List<ServiceInstance> resolveInstances(String serviceId) {
            if ("User-Service".equals(serviceId) && !allowUserServiceInstance.get()) {
                return List.of();
            }
            int port = switch (serviceId) {
                case "Auth-Service" -> 18082;
                case "User-Service" -> 18087;
                case "Employee-Service" -> 18084;
                case "Customer-Service" -> 18081;
                case "Core-Service" -> 18083;
                case "Notification-Service" -> 18086;
                default -> -1;
            };
            if (port < 0) {
                return List.of();
            }
            return List.of(new DefaultServiceInstance(serviceId + "-1", serviceId, "127.0.0.1", port, false));
        }

        private static final String ATTR_TEST_PENDING_BODY = "kaamio.test.pendingBody";

        @Bean
        GlobalFilter testPendingBodyWriter() {
            return new OrderedGlobalFilter(-50, (exchange, chain) ->
                    chain.filter(exchange).then(Mono.defer(() -> {
                        String pendingBody = exchange.getAttributes().remove(ATTR_TEST_PENDING_BODY) instanceof String s
                                ? s : null;
                        if (pendingBody == null || exchange.getResponse().isCommitted()) {
                            return Mono.empty();
                        }
                        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
                        DataBuffer buf = exchange.getResponse().bufferFactory()
                                .wrap(pendingBody.getBytes(StandardCharsets.UTF_8));
                        return exchange.getResponse().writeWith(Mono.just(buf));
                    })));
        }

        private record OrderedGlobalFilter(int order, GlobalFilter delegate) implements GlobalFilter, Ordered {
            @Override
            public int getOrder() {
                return order;
            }

            @Override
            public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
                return delegate.filter(exchange, chain);
            }
        }

        @Bean(name = "nettyRoutingFilter")
        NettyRoutingFilter stubNettyRoutingFilter(
                ObjectProvider<List<HttpHeadersFilter>> headersFiltersProvider,
                HttpClientProperties httpClientProperties
        ) {
            return new NettyRoutingFilter(mock(HttpClient.class), headersFiltersProvider, httpClientProperties) {
                @Override
                public int getOrder() {
                    return Ordered.LOWEST_PRECEDENCE;
                }

                @Override
                public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
                    URI targetUrl = exchange.getAttribute(ServerWebExchangeUtils.GATEWAY_REQUEST_URL_ATTR);
                    if (targetUrl == null) {
                        return chain.filter(exchange);
                    }
                    String path = targetUrl.getRawPath() != null ? targetUrl.getRawPath() : "/";
                    String query = targetUrl.getRawQuery() != null ? targetUrl.getRawQuery() : "";
                    int port = targetUrl.getPort();
                    HttpHeaders reqHeaders = exchange.getRequest().getHeaders();

                    return DataBufferUtils.join(exchange.getRequest().getBody())
                            .map(buf -> {
                                int len = buf.readableByteCount();
                                DataBufferUtils.release(buf);
                                return len;
                            })
                            .defaultIfEmpty(0)
                            .flatMap(bodyLength -> {
                                if (path.startsWith("/api/v1/retry-once")) {
                                    if (retryGetCounter.incrementAndGet() == 1) {
                                        return stagePendingResponse(exchange, HttpStatus.SERVICE_UNAVAILABLE, "{\"transient\":true}");
                                    }
                                    return stagePendingResponse(exchange, HttpStatus.OK, "{\"recoveredAfterGetRetry\":true}");
                                }
                                if (path.startsWith("/api/v1/payments/nonidempotent-post")) {
                                    int calls = postPaymentCounter.incrementAndGet();
                                    return stagePendingResponse(exchange, HttpStatus.SERVICE_UNAVAILABLE, "{\"postAttempts\":" + calls + "}");
                                }
                                if (path.startsWith("/api/v1/bookings/slow") && forceCoreTimeout.get()) {
                                    return Mono.delay(Duration.ofSeconds(4))
                                            .then(stagePendingResponse(exchange, HttpStatus.OK, "{\"tooLate\":true}"));
                                }
                                if (path.startsWith("/api/v1/bookings/cb-down") && forceCore503.get()) {
                                    return stagePendingResponse(exchange, HttpStatus.SERVICE_UNAVAILABLE, "{\"down\":true}");
                                }
                                if (path.startsWith("/api/v1/bookings/domain-bad") && forceCore400Domain.get()) {
                                    return stagePendingResponse(exchange, HttpStatus.BAD_REQUEST,
                                            "{\"isError\":true,\"message\":\"Booking date invalid\",\"data\":null,\"metadata\":{\"errorCode\":\"CORE_VALIDATION_ERROR\"}}");
                                }

                                String payload = """
                                        {"servicePort":%d,"path":"%s","query":"%s","bodyLength":%d,"userId":"%s","userRole":"%s","hasInternalSecret":%s,"traceId":"%s","correlationId":"%s"}
                                        """.formatted(
                                        port,
                                        path,
                                        query,
                                        bodyLength,
                                        headerOrEmpty(reqHeaders, GatewayConstants.HEADER_USER_ID),
                                        headerOrEmpty(reqHeaders, GatewayConstants.HEADER_USER_ROLE),
                                        reqHeaders.containsHeader(GatewayConstants.HEADER_INTERNAL_SECRET),
                                        headerOrEmpty(reqHeaders, GatewayConstants.HEADER_TRACE_ID),
                                        headerOrEmpty(reqHeaders, GatewayConstants.HEADER_CORRELATION_ID)
                                );
                                return stagePendingResponse(exchange, HttpStatus.OK, payload);
                            });
                }
            };
        }

        @Bean
        WebClient.Builder stubOpenApiWebClientBuilder() {
            ExchangeFunction mockExchange = request -> {
                String spec = """
                        {
                          "openapi":"3.0.3",
                          "servers":[{"url":"http://10.0.0.99:8083"}],
                          "paths":{
                            "/api/v1/services":{"get":{"summary":"List services"}},
                            "/actuator/health":{"get":{"summary":"Internal health"}},
                            "/internal/sync":{"post":{"summary":"Internal sync"}}
                          }
                        }
                        """;
                ClientResponse resp = ClientResponse.create(HttpStatus.OK)
                        .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .body(spec)
                        .build();
                return Mono.just(resp);
            };
            return WebClient.builder().exchangeFunction(mockExchange);
        }

        private static Mono<Void> stagePendingResponse(ServerWebExchange exchange, HttpStatus status, String body) {
            exchange.getResponse().setStatusCode(status);
            exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
            exchange.getAttributes().put(ATTR_TEST_PENDING_BODY, body);
            return Mono.empty();
        }

        private static String headerOrEmpty(HttpHeaders headers, String name) {
            String v = headers.getFirst(name);
            return v != null ? v : "";
        }
    }
}
