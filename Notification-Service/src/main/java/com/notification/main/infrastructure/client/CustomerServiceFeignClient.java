package com.notification.main.infrastructure.client;

import com.notification.main.infrastructure.config.FeignConfig;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import tools.jackson.databind.JsonNode;

import java.util.UUID;

@FeignClient(
        name = "${app.notification.clients.customer-service-id:Customer-Service}",
        configuration = FeignConfig.class
)
public interface CustomerServiceFeignClient {

    @GetMapping("/api/v1/customers/{customerId}/summary")
    JsonNode getCustomerSummary(@PathVariable("customerId") UUID customerId);
}
