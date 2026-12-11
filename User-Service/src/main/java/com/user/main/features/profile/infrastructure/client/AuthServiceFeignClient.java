package com.user.main.features.profile.infrastructure.client;

import com.user.main.infrastructure.config.FeignConfig;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

import java.util.Set;
import java.util.UUID;

@FeignClient(
        name = "${app.user.auth-client.service-id:Auth-Service}",
        configuration = FeignConfig.class
)
public interface AuthServiceFeignClient {

    @PostMapping("/api/v1/rbac/permissions/evaluate")
    AuthApiEnvelope<PermissionEvaluationPayload> evaluatePermissions(@RequestBody EvaluatePermissionsPayload request);

    @GetMapping("/api/v1/accounts/{userId}")
    AuthApiEnvelope<AuthAccountPayload> getAccountStatus(@PathVariable("userId") UUID userId);

    record EvaluatePermissionsPayload(
            UUID userId,
            Set<String> requiredPermissions,
            Set<String> requiredRoles,
            boolean requireAll
    ) {
    }

    record PermissionEvaluationPayload(
            UUID userId,
            boolean active,
            boolean allowed,
            Set<String> roles,
            Set<String> effectivePermissions
    ) {
    }

    record AuthAccountPayload(
            UUID userId,
            String email,
            String status,
            boolean emailVerified
    ) {
    }

    record AuthApiEnvelope<T>(
            boolean isError,
            String message,
            T data
    ) {
    }
}
