package com.gateway.main.features.docs;

import com.gateway.main.infrastructure.config.GatewayProperties;
import com.gateway.main.shared.exception.ErrorCode;
import com.gateway.main.shared.response.GatewayErrorResponseWriter;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.cloud.client.loadbalancer.reactive.ReactorLoadBalancerExchangeFilterFunction;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.time.Duration;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Unified public API discovery endpoint returning aggregated public gateway routes and
 * sanitizing downstream OpenAPI specs when enabled downstream without leaking internal URLs or actuator routes.
 */
@RestController
@RequestMapping("/v3/api-docs")
@ConditionalOnProperty(name = "app.gateway.openapi.enabled", havingValue = "true", matchIfMissing = true)
public class GatewayApiDiscoveryController {

    private static final Map<String, String> PUBLIC_SERVICE_SLUGS = Map.of(
            "auth-service", "Auth-Service",
            "user-service", "User-Service",
            "employee-service", "Employee-Service",
            "customer-service", "Customer-Service",
            "core-service", "Core-Service",
            "notification-service", "Notification-Service"
    );

    private final GatewayProperties properties;
    private final ObjectMapper objectMapper;
    private final GatewayErrorResponseWriter errorWriter;
    private final ObjectProvider<WebClient.Builder> webClientBuilderProvider;
    private final ObjectProvider<ReactorLoadBalancerExchangeFilterFunction> lbFilterProvider;
    private volatile WebClient loadBalancedWebClient;

    public GatewayApiDiscoveryController(
            GatewayProperties properties,
            ObjectMapper objectMapper,
            GatewayErrorResponseWriter errorWriter,
            ObjectProvider<WebClient.Builder> webClientBuilderProvider,
            ObjectProvider<ReactorLoadBalancerExchangeFilterFunction> lbFilterProvider
    ) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.errorWriter = errorWriter;
        this.webClientBuilderProvider = webClientBuilderProvider;
        this.lbFilterProvider = lbFilterProvider;
    }

    private WebClient getOrCreateWebClient() {
        WebClient client = this.loadBalancedWebClient;
        if (client == null) {
            synchronized (this) {
                client = this.loadBalancedWebClient;
                if (client == null) {
                    WebClient.Builder builder = webClientBuilderProvider.getIfAvailable(WebClient::builder);
                    ReactorLoadBalancerExchangeFilterFunction lbFilter = lbFilterProvider.getIfAvailable();
                    client = (lbFilter != null ? builder.filter(lbFilter) : builder).build();
                    this.loadBalancedWebClient = client;
                }
            }
        }
        return client;
    }

    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public Mono<ResponseEntity<Map<String, Object>>> getUnifiedOpenApiCatalog() {
        Map<String, Object> spec = new LinkedHashMap<>();
        spec.put("openapi", "3.0.3");
        spec.put("info", Map.of(
                "title", properties.getOpenapi().getTitle(),
                "version", properties.getOpenapi().getVersion(),
                "description", properties.getOpenapi().getDescription()
        ));
        spec.put("servers", List.of(Map.of("url", "/", "description", "API Gateway Public Entry")));
        spec.put("components", Map.of(
                "securitySchemes", Map.of(
                        "bearerAuth", Map.of(
                                "type", "http",
                                "scheme", "bearer",
                                "bearerFormat", "JWT"
                        )
                )
        ));

        Map<String, Object> paths = new LinkedHashMap<>();
        paths.put("/api/v1/auth/login", publicPostOperation("Auth-Service", "Authenticate account credentials"));
        paths.put("/api/v1/auth/register", publicPostOperation("Auth-Service", "Register a new account"));
        paths.put("/api/v1/auth/me", protectedGetOperation("Auth-Service", "Get current authenticated account"));
        paths.put("/api/v1/users/me", protectedGetOperation("User-Service", "Get current user profile"));
        paths.put("/api/v1/employees", protectedGetOperation("Employee-Service", "Search and list employees"));
        paths.put("/api/v1/customers", protectedGetOperation("Customer-Service", "List customer business accounts"));
        paths.put("/api/v1/core/services", protectedGetOperation("Core-Service", "Discover active service catalog"));
        paths.put("/api/v1/core/bookings", protectedGetOperation("Core-Service", "List customer bookings"));
        paths.put("/api/v1/notifications", protectedGetOperation("Notification-Service", "List user notifications"));
        spec.put("paths", paths);

        return Mono.just(ResponseEntity.ok(spec));
    }

    @GetMapping(value = "/swagger-config", produces = MediaType.APPLICATION_JSON_VALUE)
    public Mono<ResponseEntity<Map<String, Object>>> getSwaggerConfig() {
        List<Map<String, String>> urls = PUBLIC_SERVICE_SLUGS.keySet().stream()
                .sorted()
                .map(slug -> Map.of(
                        "name", slug,
                        "url", "/v3/api-docs/" + slug
                ))
                .toList();

        return Mono.just(ResponseEntity.ok(Map.of(
                "url", "/v3/api-docs",
                "urls", urls,
                "validatorUrl", ""
        )));
    }

    @GetMapping(value = "/{serviceSlug}", produces = MediaType.APPLICATION_JSON_VALUE)
    public Mono<Void> getServiceOpenApi(@PathVariable String serviceSlug, ServerWebExchange exchange) {
        String serviceId = PUBLIC_SERVICE_SLUGS.get(serviceSlug);
        if (serviceId == null) {
            return errorWriter.writeError(exchange, ErrorCode.NOT_FOUND, "Unknown OpenAPI documentation target");
        }

        return getOrCreateWebClient().get()
                .uri("http://" + serviceId + "/v3/api-docs")
                .retrieve()
                .bodyToMono(String.class)
                .timeout(Duration.ofSeconds(4))
                .flatMap(body -> writeSanitizedSpec(exchange, serviceSlug, body))
                .onErrorResume(ex -> errorWriter.writeError(
                        exchange,
                        ErrorCode.SERVICE_UNAVAILABLE,
                        "OpenAPI specification is unavailable for service " + serviceSlug
                ));
    }

    private Mono<Void> writeSanitizedSpec(ServerWebExchange exchange, String serviceSlug, String rawJson) {
        try {
            JsonNode tree = objectMapper.readTree(rawJson);
            if (!(tree instanceof ObjectNode root)) {
                return errorWriter.writeError(exchange, ErrorCode.BAD_GATEWAY, "Invalid downstream OpenAPI document");
            }

            // Replace internal service hostnames/ports with gateway relative public server root
            ArrayNode servers = objectMapper.createArrayNode();
            ObjectNode serverObj = objectMapper.createObjectNode();
            serverObj.put("url", "/");
            serverObj.put("description", "API Gateway Public Entry (" + serviceSlug + ")");
            servers.add(serverObj);
            root.set("servers", servers);

            // Strip any internal/actuator endpoints from public documentation
            JsonNode pathsNode = root.get("paths");
            if (pathsNode instanceof ObjectNode pathsObj) {
                Iterator<String> fieldNames = pathsObj.propertyNames().iterator();
                while (fieldNames.hasNext()) {
                    String path = fieldNames.next();
                    if (path.startsWith("/actuator") || path.contains("/internal")) {
                        fieldNames.remove();
                    }
                }
            }

            byte[] out = objectMapper.writeValueAsBytes(root);
            exchange.getResponse().setStatusCode(HttpStatus.OK);
            exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
            return exchange.getResponse().writeWith(Mono.just(exchange.getResponse().bufferFactory().wrap(out)));
        } catch (Exception ex) {
            return errorWriter.writeError(exchange, ErrorCode.BAD_GATEWAY, "Failed to sanitize downstream OpenAPI document");
        }
    }

    private Map<String, Object> publicPostOperation(String tag, String summary) {
        return Map.of("post", Map.of(
                "tags", List.of(tag),
                "summary", summary,
                "responses", Map.of("200", Map.of("description", "Standard ApiResponse"))
        ));
    }

    private Map<String, Object> protectedGetOperation(String tag, String summary) {
        return Map.of("get", Map.of(
                "tags", List.of(tag),
                "summary", summary,
                "security", List.of(Map.of("bearerAuth", List.of())),
                "responses", Map.of("200", Map.of("description", "Standard ApiResponse"))
        ));
    }
}
