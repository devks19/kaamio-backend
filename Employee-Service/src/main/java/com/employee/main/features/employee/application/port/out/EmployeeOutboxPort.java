package com.employee.main.features.employee.application.port.out;

import java.util.UUID;

public interface EmployeeOutboxPort {

    void enqueueEvent(UUID aggregateId, String eventType, String routingKey, String correlationId, Object payload);
}
