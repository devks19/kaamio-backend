package com.notification.main.infrastructure.client;

import com.notification.main.infrastructure.config.NotificationProperties;
import com.notification.main.infrastructure.security.AuthzSnapshotService;
import feign.FeignException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.time.Duration;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

@Slf4j
@Component
public class UpstreamDirectoryAdapter implements UpstreamDirectoryPort, AuthzSnapshotService.AuthPermissionLookup {

    private final ObjectProvider<AuthServiceFeignClient> authClientProvider;
    private final ObjectProvider<UserServiceFeignClient> userClientProvider;
    private final ObjectProvider<EmployeeServiceFeignClient> employeeClientProvider;
    private final ObjectProvider<CustomerServiceFeignClient> customerClientProvider;
    private final NotificationProperties properties;
    private final CircuitBreaker circuitBreaker;
    private final Retry retry;

    public UpstreamDirectoryAdapter(
            ObjectProvider<AuthServiceFeignClient> authClientProvider,
            ObjectProvider<UserServiceFeignClient> userClientProvider,
            ObjectProvider<EmployeeServiceFeignClient> employeeClientProvider,
            ObjectProvider<CustomerServiceFeignClient> customerClientProvider,
            NotificationProperties properties
    ) {
        this.authClientProvider = authClientProvider;
        this.userClientProvider = userClientProvider;
        this.employeeClientProvider = employeeClientProvider;
        this.customerClientProvider = customerClientProvider;
        this.properties = properties;

        this.circuitBreaker = CircuitBreaker.of("notification-upstream-directory", CircuitBreakerConfig.custom()
                .failureRateThreshold(50)
                .slidingWindowSize(10)
                .minimumNumberOfCalls(3)
                .waitDurationInOpenState(properties.getClients().getFailureBackoff())
                .ignoreExceptions(FeignException.FeignClientException.class)
                .build());

        this.retry = Retry.of("notification-upstream-retry", RetryConfig.custom()
                .maxAttempts(2)
                .waitDuration(Duration.ofMillis(100))
                .retryOnException(ex -> !(ex instanceof FeignException.FeignClientException))
                .build());
    }

    @Override
    public AuthzSnapshotService.AuthzSnapshot fetchAuthorities(UUID userId) {
        if (!properties.getClients().isEnabled() || userId == null) {
            return null;
        }
        AuthServiceFeignClient client = authClientProvider.getIfAvailable();
        if (client == null) {
            return null;
        }
        try {
            JsonNode response = executeProtected(() -> client.evaluatePermissions(
                    new AuthServiceFeignClient.PermissionEvaluateRequest(userId, Set.of(), Set.of(), false)
            ));
            JsonNode data = unwrapData(response);
            if (data == null || data.isNull()) {
                return null;
            }
            boolean active = !data.has("active") || data.get("active").asBoolean(true);
            return new AuthzSnapshotService.AuthzSnapshot(
                    active,
                    readStringSet(data.get("roles")),
                    readStringSet(data.get("effectivePermissions"))
            );
        } catch (Exception ex) {
            log.warn("Auth-Service permission lookup degraded for userId={}: {}", userId, ex.getMessage());
            return null;
        }
    }

    @Override
    public RecipientContact resolveUserContact(UUID userId) {
        if (!properties.getClients().isEnabled() || userId == null) {
            return null;
        }
        UserServiceFeignClient userClient = userClientProvider.getIfAvailable();
        if (userClient != null) {
            try {
                JsonNode data = unwrapData(executeProtected(() -> userClient.getUserProfile(userId)));
                if (data != null && !data.isNull()) {
                    String email = textOrNull(data, "email");
                    String displayName = firstNonBlank(
                            textOrNull(data, "displayName"),
                            joinName(textOrNull(data, "firstName"), textOrNull(data, "lastName")),
                            email
                    );
                    if (email != null) {
                        return new RecipientContact(userId, displayName, email, null);
                    }
                }
            } catch (Exception ex) {
                log.debug("User-Service profile lookup failed for userId={}: {}", userId, ex.getMessage());
            }
        }

        AuthServiceFeignClient authClient = authClientProvider.getIfAvailable();
        if (authClient != null) {
            try {
                JsonNode data = unwrapData(executeProtected(() -> authClient.getAccountStatus(userId)));
                if (data != null && !data.isNull()) {
                    String email = textOrNull(data, "email");
                    if (email != null) {
                        return new RecipientContact(userId, email, email, null);
                    }
                }
            } catch (Exception ex) {
                log.debug("Auth-Service account lookup failed for userId={}: {}", userId, ex.getMessage());
            }
        }
        return null;
    }

    @Override
    public RecipientContact resolveCustomerContact(UUID customerId) {
        if (!properties.getClients().isEnabled() || customerId == null) {
            return null;
        }
        CustomerServiceFeignClient client = customerClientProvider.getIfAvailable();
        if (client == null) {
            return null;
        }
        try {
            JsonNode data = unwrapData(executeProtected(() -> client.getCustomerSummary(customerId)));
            if (data == null || data.isNull()) {
                return null;
            }
            UUID authUserId = parseUuidOrNull(textOrNull(data, "authUserId"));
            return new RecipientContact(
                    authUserId,
                    textOrNull(data, "fullName"),
                    textOrNull(data, "email"),
                    textOrNull(data, "phoneNumber")
            );
        } catch (Exception ex) {
            log.warn("Customer-Service contact lookup failed for customerId={}: {}", customerId, ex.getMessage());
            return null;
        }
    }

    @Override
    public RecipientContact resolveEmployeeContact(UUID employeeId) {
        if (!properties.getClients().isEnabled() || employeeId == null) {
            return null;
        }
        EmployeeServiceFeignClient client = employeeClientProvider.getIfAvailable();
        if (client == null) {
            return null;
        }
        try {
            JsonNode data = unwrapData(executeProtected(() -> client.getEmployeeSummary(employeeId)));
            if (data == null || data.isNull()) {
                return null;
            }
            UUID authUserId = parseUuidOrNull(textOrNull(data, "authUserId"));
            return new RecipientContact(
                    authUserId,
                    textOrNull(data, "fullName"),
                    textOrNull(data, "workEmail"),
                    null
            );
        } catch (Exception ex) {
            log.warn("Employee-Service contact lookup failed for employeeId={}: {}", employeeId, ex.getMessage());
            return null;
        }
    }

    private <T> T executeProtected(Supplier<T> action) {
        Supplier<T> retried = Retry.decorateSupplier(retry, action);
        return circuitBreaker.executeSupplier(retried);
    }

    private JsonNode unwrapData(JsonNode root) {
        if (root == null || root.isNull()) {
            return null;
        }
        return root.has("data") ? root.get("data") : root;
    }

    private String textOrNull(JsonNode node, String field) {
        if (node == null || !node.has(field) || node.get(field).isNull()) {
            return null;
        }
        String val = node.get(field).asString();
        return (val == null || val.isBlank()) ? null : val.trim();
    }

    private UUID parseUuidOrNull(String raw) {
        if (raw == null) return null;
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private String firstNonBlank(String... candidates) {
        for (String c : candidates) {
            if (c != null && !c.isBlank()) return c;
        }
        return null;
    }

    private String joinName(String first, String last) {
        if (first == null && last == null) return null;
        if (first == null) return last;
        if (last == null) return first;
        return first + " " + last;
    }

    private Set<String> readStringSet(JsonNode node) {
        if (node == null || !node.isArray()) {
            return Set.of();
        }
        Set<String> result = new HashSet<>();
        node.forEach(item -> result.add(item.asString()));
        return result;
    }
}
