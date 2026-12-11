package com.core.main.features.lifecycle.application.port;

import java.util.UUID;

public interface CoreOutboxPort {

    void enqueueEvent(
            String aggregateType,
            UUID aggregateId,
            String eventType,
            String routingKey,
            String correlationId,
            Object payload
    );
}
