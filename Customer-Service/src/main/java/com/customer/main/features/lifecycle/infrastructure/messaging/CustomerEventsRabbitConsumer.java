package com.customer.main.features.lifecycle.infrastructure.messaging;

import com.customer.main.features.lifecycle.application.service.CustomerLifecycleEventHandlerService;
import com.customer.main.infrastructure.config.RabbitMqConfig;
import com.customer.main.shared.constants.SecurityConstants;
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
import java.time.Instant;
import java.util.Date;

@Slf4j
@Component
@ConditionalOnProperty(name = "app.customer.messaging.enabled", havingValue = "true")
@RequiredArgsConstructor
public class CustomerEventsRabbitConsumer {

    private final CustomerLifecycleEventHandlerService handlerService;

    @RabbitListener(queues = RabbitMqConfig.CUST_AUTH_ACCOUNT_QUEUE)
    public void onAuthAccountEvent(Message message) {
        processMessage(message);
    }

    @RabbitListener(queues = RabbitMqConfig.CUST_AUTH_PERMS_QUEUE)
    public void onAuthPermissionsEvent(Message message) {
        processMessage(message);
    }

    @RabbitListener(queues = RabbitMqConfig.CUST_USER_PROFILE_QUEUE)
    public void onUserProfileEvent(Message message) {
        processMessage(message);
    }

    private void processMessage(Message message) {
        MessageProperties props = message.getMessageProperties();
        String correlationId = props.getCorrelationId();
        if (correlationId != null && !correlationId.isBlank()) {
            MDC.put(SecurityConstants.MDC_TRACE_ID, correlationId);
        }
        try {
            String payload = new String(message.getBody(), StandardCharsets.UTF_8);
            String eventType = headerAsString(props, "eventType");
            int eventVersion = headerAsInt(props, "eventVersion", 1);
            Date ts = props.getTimestamp();
            Instant occurredAt = ts != null ? ts.toInstant() : null;

            handlerService.processEvent(
                    props.getMessageId(),
                    eventType,
                    eventVersion,
                    correlationId,
                    occurredAt,
                    payload
            );
        } catch (IllegalArgumentException ex) {
            log.error("Permanent malformed event rejected to DLQ messageId={}: {}",
                    props.getMessageId(), ex.getMessage());
            throw new AmqpRejectAndDontRequeueException("Malformed event routed to DLQ", ex);
        } finally {
            MDC.remove(SecurityConstants.MDC_TRACE_ID);
        }
    }

    private String headerAsString(MessageProperties props, String name) {
        Object val = props.getHeader(name);
        return val != null ? val.toString() : null;
    }

    private int headerAsInt(MessageProperties props, String name, int fallback) {
        Object val = props.getHeader(name);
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
