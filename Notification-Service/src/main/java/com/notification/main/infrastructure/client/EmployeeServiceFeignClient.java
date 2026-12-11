package com.notification.main.infrastructure.client;

import com.notification.main.infrastructure.config.FeignConfig;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import tools.jackson.databind.JsonNode;

import java.util.UUID;

@FeignClient(
        name = "${app.notification.clients.employee-service-id:Employee-Service}",
        configuration = FeignConfig.class
)
public interface EmployeeServiceFeignClient {

    @GetMapping("/api/v1/employees/{employeeId}/summary")
    JsonNode getEmployeeSummary(@PathVariable("employeeId") UUID employeeId);
}
