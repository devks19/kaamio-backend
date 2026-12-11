package com.customer.main.features.customer.application.port.out;

import java.util.UUID;

public interface CustomerOutboxPort {

    void enqueueEvent(UUID aggregateId, String eventType, String routingKey, String correlationId, Object payload);
}
