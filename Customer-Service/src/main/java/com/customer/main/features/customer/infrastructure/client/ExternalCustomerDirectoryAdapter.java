package com.customer.main.features.customer.infrastructure.client;

import com.customer.main.features.customer.application.port.out.AuthAccountPort;
import com.customer.main.features.customer.application.port.out.UserProfilePort;
import com.customer.main.infrastructure.config.CustomerProperties;
import com.customer.main.infrastructure.security.AuthzSnapshotService;
import com.customer.main.shared.exception.ErrorCode;
import com.customer.main.shared.exception.ExternalServiceException;
import com.customer.main.shared.exception.ValidationException;
import feign.FeignException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.time.Clock;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

@Slf4j
@Component
public class ExternalCustomerDirectoryAdapter
        implements AuthAccountPort, UserProfilePort, AuthzSnapshotService.AuthPermissionLookup {

    private final ObjectProvider<AuthServiceFeignClient> authClientProvider;
    private final ObjectProvider<UserServiceFeignClient> userClientProvider;
    private final CustomerProperties customerProperties;
    private final Clock clock;

    private volatile long authSuspendedUntilMillis;
    private volatile long userSuspendedUntilMillis;

    public ExternalCustomerDirectoryAdapter(
            ObjectProvider<AuthServiceFeignClient> authClientProvider,
            ObjectProvider<UserServiceFeignClient> userClientProvider,
            CustomerProperties customerProperties,
            Clock clock
    ) {
        this.authClientProvider = authClientProvider;
        this.userClientProvider = userClientProvider;
        this.customerProperties = customerProperties;
        this.clock = clock;
    }

    @Override
    public AuthzSnapshotService.AuthzSnapshot fetchAuthorities(UUID userId) {
        if (!customerProperties.getClients().isEnabled() || isSuspended(authSuspendedUntilMillis)) {
            return null;
        }
        AuthServiceFeignClient client = authClientProvider.getIfAvailable();
        if (client == null) {
            return null;
        }
        try {
            JsonNode response = client.evaluatePermissions(
                    new AuthServiceFeignClient.PermissionEvaluateRequest(userId, Set.of(), Set.of(), false)
            );
            JsonNode data = unwrapData(response);
            if (data == null || data.isNull()) {
                return null;
            }
            boolean active = !data.has("active") || data.get("active").asBoolean(true);
            Set<String> roles = readStringSet(data.get("roles"));
            Set<String> permissions = readStringSet(data.get("effectivePermissions"));
            return new AuthzSnapshotService.AuthzSnapshot(active, roles, permissions);
        } catch (Exception ex) {
            authSuspendedUntilMillis = recordBackoff("Auth-Service permission lookup", ex);
            return null;
        }
    }

    @Override
    public AuthAccountSnapshot findAccount(UUID authUserId) {
        if (!customerProperties.getClients().isEnabled()) {
            return null;
        }
        if (isSuspended(authSuspendedUntilMillis)) {
            throw new ExternalServiceException(
                    ErrorCode.EXTERNAL_SERVICE_UNAVAILABLE,
                    "Auth Service is temporarily unavailable"
            );
        }
        AuthServiceFeignClient client = authClientProvider.getIfAvailable();
        if (client == null) {
            return null;
        }
        try {
            JsonNode response = client.getAccount(authUserId);
            JsonNode data = unwrapData(response);
            if (data == null || data.isNull()) {
                throw new ValidationException("Referenced authUserId does not exist in Auth Service");
            }
            String email = readText(data, "email");
            String status = readText(data, "status");
            boolean emailVerified = data.has("emailVerified") && data.get("emailVerified").asBoolean(false);
            return new AuthAccountSnapshot(authUserId, email, status, emailVerified);
        } catch (FeignException.NotFound ex) {
            throw new ValidationException("Referenced authUserId was not found in Auth Service");
        } catch (ValidationException ex) {
            throw ex;
        } catch (Exception ex) {
            authSuspendedUntilMillis = recordBackoff("Auth-Service account verification", ex);
            throw new ExternalServiceException(
                    ErrorCode.EXTERNAL_SERVICE_UNAVAILABLE,
                    "Unable to verify account with Auth Service",
                    ex
            );
        }
    }

    @Override
    public UserProfileSnapshot findProfile(UUID authUserId) {
        if (!customerProperties.getClients().isEnabled() || isSuspended(userSuspendedUntilMillis)) {
            return null;
        }
        UserServiceFeignClient client = userClientProvider.getIfAvailable();
        if (client == null) {
            return null;
        }
        try {
            JsonNode response = client.getUserProfile(authUserId);
            JsonNode data = unwrapData(response);
            if (data == null || data.isNull()) {
                return null;
            }
            String email = readText(data, "email");
            String displayName = readText(data, "displayName");
            if (displayName == null || displayName.isBlank()) {
                String first = readText(data, "firstName");
                String last = readText(data, "lastName");
                displayName = ((first != null ? first : "") + " " + (last != null ? last : "")).trim();
            }
            String profileStatus = readText(data, "profileStatus");
            return new UserProfileSnapshot(authUserId, email, displayName, profileStatus);
        } catch (FeignException.NotFound ex) {
            return null;
        } catch (Exception ex) {
            userSuspendedUntilMillis = recordBackoff("User-Service profile lookup", ex);
            return null;
        }
    }

    private JsonNode unwrapData(JsonNode response) {
        if (response == null || response.isNull()) {
            return null;
        }
        return response.has("data") ? response.get("data") : response;
    }

    private String readText(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return (value == null || value.isNull()) ? null : value.asString();
    }

    private Set<String> readStringSet(JsonNode arrayNode) {
        if (arrayNode == null || !arrayNode.isArray()) {
            return Set.of();
        }
        Set<String> result = new HashSet<>();
        for (JsonNode element : arrayNode) {
            if (!element.isNull()) {
                result.add(element.asString());
            }
        }
        return Set.copyOf(result);
    }

    private boolean isSuspended(long untilMillis) {
        return clock.instant().toEpochMilli() < untilMillis;
    }

    private long recordBackoff(String operation, Exception ex) {
        long backoffMillis = customerProperties.getClients().getFailureBackoff().toMillis();
        log.warn("{} failed; opening circuit backoff for {} ms: {}", operation, backoffMillis, ex.getMessage());
        return clock.instant().toEpochMilli() + backoffMillis;
    }
}
