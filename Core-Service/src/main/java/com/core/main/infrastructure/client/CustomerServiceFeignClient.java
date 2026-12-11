package com.core.main.infrastructure.client;

import com.core.main.infrastructure.config.FeignConfig;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import tools.jackson.databind.JsonNode;

import java.util.UUID;

@FeignClient(
        name = "${app.core.clients.customer-service-id:Customer-Service}",
        configuration = FeignConfig.class
)
public interface CustomerServiceFeignClient {

    @GetMapping("/api/v1/customers/{customerId}/summary")
    JsonNode getCustomerSummary(@PathVariable("customerId") UUID customerId);

    @GetMapping("/api/v1/customers/{customerId}/addresses/{addressId}")
    JsonNode getCustomerAddress(
            @PathVariable("customerId") UUID customerId,
            @PathVariable("addressId") UUID addressId
    );
}
