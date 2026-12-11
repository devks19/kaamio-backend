package com.notification.main;

import com.notification.main.features.lifecycle.application.service.UpstreamEventDispatcherService;
import com.notification.main.features.lifecycle.infrastructure.messaging.UpstreamEventsRabbitConsumer;
import com.notification.main.features.lifecycle.infrastructure.persistence.repository.JpaNotificationEventInboxRepository;
import com.notification.main.features.notification.infrastructure.persistence.entity.NotificationEntity;
import com.notification.main.features.notification.infrastructure.persistence.repository.JpaNotificationRepository;
import com.notification.main.infrastructure.client.UpstreamDirectoryAdapter;
import com.notification.main.infrastructure.client.UpstreamDirectoryPort;
import com.notification.main.infrastructure.observability.NotificationMetrics;
import com.notification.main.shared.constants.MessagingConstants;
import com.notification.main.shared.constants.SecurityConstants;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@SpringBootTest
@ActiveProfiles("test")
class Phase82CrossServiceNotificationIntegrationTest {

    @Autowired
    private UpstreamEventDispatcherService eventDispatcher;

    @Autowired
    private JpaNotificationRepository notificationRepository;

    @Autowired
    private JpaNotificationEventInboxRepository inboxRepository;

    @Autowired
    private NotificationMetrics notificationMetrics;

    @Autowired
    private MeterRegistry meterRegistry;

    @MockitoBean
    private UpstreamDirectoryAdapter mockDirectory;

    @Test
    void consumesAlignedUpstreamEventContractsWithFallbackTraceCleanupAndDlqProtection() {
        UpstreamEventsRabbitConsumer consumer = new UpstreamEventsRabbitConsumer(eventDispatcher, notificationMetrics);

        UUID customerId = UUID.randomUUID();
        UUID customerAuthId = UUID.randomUUID();
        UUID providerId = UUID.randomUUID();
        UUID providerAuthId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();

        // Customer directory temporarily degraded during CustomerCreated -> payload email fallback still delivers
        when(mockDirectory.resolveCustomerContact(customerId)).thenReturn(null);
        String custEvtId = "p82-cust-" + UUID.randomUUID();
        Message custMsg = MessageBuilder.withBody("""
                        {
                          "customerId":"%s",
                          "authUserId":"",
                          "customerCode":"CUST-P8201",
                          "customerType":"GUEST",
                          "fullName":"Guest Email Fallback",
                          "email":"fallback@kaamio.test",
                          "status":"ACTIVE",
                          "accountStatus":"UNLINKED"
                        }
                        """.formatted(customerId).getBytes(StandardCharsets.UTF_8))
                .setMessageId(custEvtId)
                .setCorrelationId("trace-p82-cust")
                .setHeader("eventType", MessagingConstants.EVENT_CUSTOMER_CREATED)
                .setHeader("eventVersion", 1)
                .build();
        consumer.onCustomerEvent(custMsg);
        assertThat(MDC.get(SecurityConstants.MDC_TRACE_ID)).isNull();

        NotificationEntity custNotif = notificationRepository.findByEventId(custEvtId).orElseThrow();
        assertThat(custNotif.getRecipientAddress()).isEqualTo("fallback@kaamio.test");
        assertThat(custNotif.getCorrelationId()).isEqualTo("trace-p82-cust");

        // Core OrderAssigned -> Employee provider notification
        when(mockDirectory.resolveEmployeeContact(providerId)).thenReturn(
                new UpstreamDirectoryPort.RecipientContact(providerAuthId, "Ravi Tech", "ravi@kaamio.test", null)
        );
        String assignedEvtId = "p82-ord-assign-" + UUID.randomUUID();
        Message assignedMsg = MessageBuilder.withBody("""
                        {
                          "orderId":"%s",
                          "orderNumber":"ORD-08201",
                          "customerId":"%s",
                          "assignmentId":"%s",
                          "providerId":"%s"
                        }
                        """.formatted(orderId, customerId, UUID.randomUUID(), providerId).getBytes(StandardCharsets.UTF_8))
                .setMessageId(assignedEvtId)
                .setCorrelationId("trace-p82-assign")
                .setHeader("eventType", MessagingConstants.EVENT_ORDER_ASSIGNED)
                .setHeader("eventVersion", 1)
                .build();
        consumer.onCoreEvent(assignedMsg);
        NotificationEntity provNotif = notificationRepository.findByEventId(assignedEvtId).orElseThrow();
        assertThat(provNotif.getRecipientAddress()).isEqualTo("ravi@kaamio.test");
        assertThat(provNotif.getRenderedSubject()).contains("ORD-08201");

        // Core OrderStatusChanged from ProviderAssignmentService (now carries customerId & reason)
        when(mockDirectory.resolveCustomerContact(customerId)).thenReturn(
                new UpstreamDirectoryPort.RecipientContact(customerAuthId, "Meera Customer", "meera@kaamio.test", "+919800001122")
        );
        String statusEvtId = "p82-ord-status-" + UUID.randomUUID();
        Message statusMsg = MessageBuilder.withBody("""
                        {
                          "orderId":"%s",
                          "orderNumber":"ORD-08201",
                          "customerId":"%s",
                          "previousStatus":"CONFIRMED",
                          "newStatus":"ASSIGNED",
                          "reason":"Assigned provider %s"
                        }
                        """.formatted(orderId, customerId, providerId).getBytes(StandardCharsets.UTF_8))
                .setMessageId(statusEvtId)
                .setCorrelationId("trace-p82-status")
                .setHeader("eventType", MessagingConstants.EVENT_ORDER_STATUS_CHANGED)
                .setHeader("eventVersion", 1)
                .build();
        consumer.onCoreEvent(statusMsg);
        NotificationEntity custStatusNotif = notificationRepository.findByEventId(statusEvtId).orElseThrow();
        assertThat(custStatusNotif.getRecipientAddress()).isEqualTo("meera@kaamio.test");
        assertThat(custStatusNotif.getRenderedBody()).contains("ASSIGNED");

        // Redelivery of exact same messageId must be suppressed idempotently
        consumer.onCoreEvent(statusMsg);
        assertThat(inboxRepository.existsByEventId(statusEvtId)).isTrue();
        assertThat(notificationRepository.findAll().stream()
                .filter(n -> statusEvtId.equals(n.getEventId()))
                .count()).isEqualTo(1);

        // Poison malformed message -> routes to DLQ via AmqpRejectAndDontRequeueException and cleans MDC
        double dlqBefore = meterRegistry.counter("notification.dlq").count();
        Message poison = MessageBuilder.withBody("{corrupted".getBytes(StandardCharsets.UTF_8))
                .setMessageId("p82-poison-" + UUID.randomUUID())
                .setCorrelationId("trace-poison")
                .setHeader("eventType", MessagingConstants.EVENT_BOOKING_CREATED)
                .setHeader("eventVersion", 1)
                .build();
        assertThatThrownBy(() -> consumer.onCoreEvent(poison))
                .isInstanceOf(AmqpRejectAndDontRequeueException.class);
        assertThat(MDC.get(SecurityConstants.MDC_TRACE_ID)).isNull();
        assertThat(meterRegistry.counter("notification.dlq").count()).isGreaterThan(dlqBefore);
    }
}
