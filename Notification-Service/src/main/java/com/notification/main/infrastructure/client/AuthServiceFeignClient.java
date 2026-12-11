package com.notification.main.infrastructure.client;

import com.notification.main.infrastructure.config.FeignConfig;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import tools.jackson.databind.JsonNode;

import java.util.Set;
import java.util.UUID;

@FeignClient(
        name = "${app.notification.clients.auth-service-id:Auth-Service}",
        configuration = FeignConfig.class
)
public interface AuthServiceFeignClient {

    @PostMapping("/api/v1/rbac/permissions/evaluate")
    JsonNode evaluatePermissions(@RequestBody PermissionEvaluateRequest request);

    @GetMapping("/api/v1/accounts/{userId}")
    JsonNode getAccountStatus(@PathVariable("userId") UUID userId);

    record PermissionEvaluateRequest(
            UUID userId,
            Set<String> requiredPermissions,
            Set<String> requiredRoles,
            boolean requireAll
    ) {
    }
}
