package com.notification.main.features.lifecycle.infrastructure.messaging;

import com.notification.main.features.lifecycle.application.service.UpstreamEventDispatcherService;
import com.notification.main.infrastructure.config.RabbitMqConfig;
import com.notification.main.infrastructure.observability.NotificationMetrics;
import com.notification.main.shared.constants.SecurityConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

@Slf4j
@Component
@ConditionalOnProperty(name = "app.notification.messaging.enabled", havingValue = "true")
@RequiredArgsConstructor
public class UpstreamEventsRabbitConsumer {

    private final UpstreamEventDispatcherService dispatcherService;
    private final NotificationMetrics metrics;

    @RabbitListener(queues = RabbitMqConfig.AUTH_QUEUE)
    public void onAuthEvent(Message message) {
        handle("AUTH_SERVICE", message);
    }

    @RabbitListener(queues = RabbitMqConfig.USER_QUEUE)
    public void onUserEvent(Message message) {
        handle("USER_SERVICE", message);
    }

    @RabbitListener(queues = RabbitMqConfig.EMPLOYEE_QUEUE)
    public void onEmployeeEvent(Message message) {
        handle("EMPLOYEE_SERVICE", message);
    }

    @RabbitListener(queues = RabbitMqConfig.CUSTOMER_QUEUE)
    public void onCustomerEvent(Message message) {
        handle("CUSTOMER_SERVICE", message);
    }

    @RabbitListener(queues = RabbitMqConfig.CORE_QUEUE)
    public void onCoreEvent(Message message) {
        handle("CORE_SERVICE", message);
    }

    private void handle(String sourceService, Message message) {
        MessageProperties props = message.getMessageProperties();
        String correlationId = props.getCorrelationId();
        if (correlationId != null && !correlationId.isBlank()) {
            MDC.put(SecurityConstants.MDC_TRACE_ID, correlationId);
        }
        try {
            String payload = new String(message.getBody(), StandardCharsets.UTF_8);
            String eventType = headerAsString(props, "eventType");
            int eventVersion = headerAsInt(props, "eventVersion", 1);

            dispatcherService.processEvent(
                    props.getMessageId(),
                    eventType,
                    eventVersion,
                    sourceService,
                    props.getReceivedRoutingKey(),
                    correlationId,
                    payload
            );
        } catch (IllegalArgumentException ex) {
            metrics.incrementDlq();
            log.error("Poison/malformed event routed to DLQ source={} messageId={}: {}",
                    sourceService, props.getMessageId(), ex.getMessage());
            throw new AmqpRejectAndDontRequeueException("Malformed or invalid event routed to DLQ", ex);
        } finally {
            MDC.remove(SecurityConstants.MDC_TRACE_ID);
        }
    }

    private String headerAsString(MessageProperties props, String key) {
        Object val = props.getHeader(key);
        return val != null ? val.toString() : null;
    }

    private int headerAsInt(MessageProperties props, String key, int fallback) {
        Object val = props.getHeader(key);
        if (val instanceof Number n) {
            return n.intValue();
        }
        if (val instanceof String s) {
            try {
                return Integer.parseInt(s);
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }
}
