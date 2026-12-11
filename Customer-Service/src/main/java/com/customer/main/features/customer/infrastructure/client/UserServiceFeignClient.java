package com.customer.main.features.customer.infrastructure.client;

import com.customer.main.infrastructure.config.FeignConfig;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import tools.jackson.databind.JsonNode;

import java.util.UUID;

@FeignClient(
        name = "${app.customer.clients.user-service-id:User-Service}",
        configuration = FeignConfig.class
)
public interface UserServiceFeignClient {

    @GetMapping("/api/v1/users/{userId}")
    JsonNode getUserProfile(@PathVariable("userId") UUID userId);
}
