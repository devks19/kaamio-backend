package com.notification.main.features.lifecycle.application.service;

import com.notification.main.features.lifecycle.infrastructure.persistence.entity.NotificationEventInboxEntity;
import com.notification.main.features.lifecycle.infrastructure.persistence.repository.JpaNotificationEventInboxRepository;
import com.notification.main.features.notification.application.service.NotificationApplicationService;
import com.notification.main.features.notification.domain.enums.NotificationCategory;
import com.notification.main.features.notification.domain.enums.NotificationChannel;
import com.notification.main.features.notification.domain.enums.RecipientType;
import com.notification.main.features.notification.domain.policy.RecipientValidator;
import com.notification.main.features.preference.application.service.NotificationPreferenceService;
import com.notification.main.infrastructure.client.UpstreamDirectoryPort;
import com.notification.main.infrastructure.security.AuthzSnapshotService;
import com.notification.main.shared.constants.MessagingConstants;
import com.notification.main.shared.utility.SensitiveDataRedactor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Idempotently consumes verified upstream RabbitMQ events (Auth, User, Employee, Customer, Core)
 * and materializes channel-specific notifications without cross-service DB coupling.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UpstreamEventDispatcherService {

    private static final Pattern TOKEN_FIELD_PATTERN =
            Pattern.compile("(\"token\"\\s*:\\s*\")[^\"]*(\")", Pattern.CASE_INSENSITIVE);

    private final JpaNotificationEventInboxRepository inboxRepository;
    private final NotificationApplicationService notificationService;
    private final NotificationPreferenceService preferenceService;
    private final UpstreamDirectoryPort upstreamDirectoryPort;
    private final AuthzSnapshotService authzSnapshotService;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public boolean processEvent(
            String eventId,
            String eventType,
            int eventVersion,
            String sourceService,
            String routingKey,
            String correlationId,
            String rawPayload
    ) {
        if (eventId == null || eventId.isBlank() || eventType == null || eventType.isBlank()) {
            throw new IllegalArgumentException("Inbound event requires non-blank messageId/eventId and eventType");
        }
        if (rawPayload == null || rawPayload.isBlank()) {
            throw new IllegalArgumentException("Inbound event requires non-blank JSON payload");
        }
        if (inboxRepository.existsByEventId(eventId)) {
            return false;
        }

        JsonNode payload;
        try {
            payload = objectMapper.readTree(rawPayload);
        } catch (Exception ex) {
            throw new IllegalArgumentException("Malformed JSON payload in event " + eventId, ex);
        }

        String outcome = dispatchByEventType(eventId, eventType, sourceService, routingKey, correlationId, payload);

        NotificationEventInboxEntity inbox = new NotificationEventInboxEntity();
        inbox.setId(UUID.randomUUID());
        inbox.setEventId(eventId);
        inbox.setEventType(eventType);
        inbox.setEventVersion(Math.max(eventVersion, 1));
        inbox.setSourceService(sourceService != null ? sourceService : "UNKNOWN");
        inbox.setRoutingKey(routingKey);
        inbox.setCorrelationId(correlationId);
        inbox.setPayload(redactTokens(rawPayload));
        inbox.setProcessingOutcome(outcome);
        inbox.setProcessedAt(clock.instant());
        try {
            inboxRepository.saveAndFlush(inbox);
            return true;
        } catch (DataIntegrityViolationException ex) {
            return false;
        }
    }

    private String dispatchByEventType(
            String eventId,
            String eventType,
            String sourceService,
            String routingKey,
            String correlationId,
            JsonNode payload
    ) {
        return switch (eventType) {
            case MessagingConstants.EVENT_ACCOUNT_REGISTERED -> handleAccountRegistered(eventId, correlationId, payload);
            case MessagingConstants.EVENT_EMAIL_VERIFICATION_REQUESTED ->
                    handleAuthTokenEmail(eventId, correlationId, payload, "EMAIL_VERIFICATION_EMAIL");
            case MessagingConstants.EVENT_PASSWORD_RESET_REQUESTED ->
                    handleAuthTokenEmail(eventId, correlationId, payload, "PASSWORD_RESET_EMAIL");
            case MessagingConstants.EVENT_ACCOUNT_STATUS_CHANGED ->
                    handleAccountStatusChanged(eventId, correlationId, payload);
            case MessagingConstants.EVENT_PERMISSIONS_INVALIDATED -> {
                UUID userId = parseUuid(text(payload, "userId"));
                if (userId != null) {
                    authzSnapshotService.evictUserAuthz(userId);
                }
                yield "PROCESSED_CACHE_EVICT";
            }

            case MessagingConstants.EVENT_USER_PROFILE_ACTIVATED ->
                    handleUserProfileLifecycle(eventId, correlationId, payload, "ACTIVATED", "Profile activated");
            case MessagingConstants.EVENT_USER_PROFILE_DEACTIVATED -> {
                UUID userId = parseUuid(text(payload, "userId"));
                String reason = firstNonBlank(text(payload, "reason"), "DEACTIVATED");
                if (userId != null) {
                    preferenceService.suppressOptionalPreferencesOnDeactivation(userId, reason);
                }
                yield handleUserProfileLifecycle(eventId, correlationId, payload, "DEACTIVATED", reason);
            }
            case MessagingConstants.EVENT_USER_PROFILE_CREATED, MessagingConstants.EVENT_USER_PROFILE_UPDATED ->
                    "PROCESSED_SYNC";

            case MessagingConstants.EVENT_EMPLOYEE_CREATED,
                 MessagingConstants.EVENT_EMPLOYEE_ACTIVATED,
                 MessagingConstants.EVENT_EMPLOYEE_DEACTIVATED,
                 MessagingConstants.EVENT_EMPLOYEE_DELETED ->
                    handleEmployeeLifecycle(eventId, eventType, correlationId, payload);

            case MessagingConstants.EVENT_CUSTOMER_CREATED,
                 MessagingConstants.EVENT_CUSTOMER_ACTIVATED,
                 MessagingConstants.EVENT_CUSTOMER_SUSPENDED,
                 MessagingConstants.EVENT_CUSTOMER_DEACTIVATED ->
                    handleCustomerLifecycle(eventId, eventType, correlationId, payload);

            case MessagingConstants.EVENT_SERVICE_REQUEST_CREATED ->
                    handleBookingLifecycle(eventId, correlationId, payload, "Service request submitted",
                            firstNonBlank(text(payload, "requestId"), "N/A"), "N/A",
                            "Status: " + firstNonBlank(text(payload, "status"), "DRAFT"), false);
            case MessagingConstants.EVENT_BOOKING_CREATED ->
                    handleBookingLifecycle(eventId, correlationId, payload, "Booking created",
                            firstNonBlank(text(payload, "bookingId"), "N/A"),
                            firstNonBlank(text(payload, "orderId"), "N/A"),
                            "Total: " + firstNonBlank(text(payload, "totalAmount"), "0") + " " + firstNonBlank(text(payload, "currency"), "INR"),
                            false);
            case MessagingConstants.EVENT_BOOKING_CONFIRMED ->
                    handleBookingLifecycle(eventId, correlationId, payload, "Booking confirmed",
                            firstNonBlank(text(payload, "bookingId"), "N/A"),
                            firstNonBlank(text(payload, "orderId"), "N/A"),
                            "Your booking has been confirmed",
                            true);
            case MessagingConstants.EVENT_BOOKING_CANCELLED ->
                    handleBookingLifecycle(eventId, correlationId, payload, "Booking cancelled",
                            firstNonBlank(text(payload, "bookingId"), "N/A"),
                            firstNonBlank(text(payload, "orderId"), "N/A"),
                            "Reason: " + firstNonBlank(text(payload, "reason"), "Cancelled"),
                            false);

            case MessagingConstants.EVENT_ORDER_ASSIGNED ->
                    handleOrderAssigned(eventId, correlationId, payload);
            case MessagingConstants.EVENT_ORDER_STATUS_CHANGED ->
                    handleOrderStatusChanged(eventId, correlationId, payload);

            case MessagingConstants.EVENT_PAYMENT_INITIATED,
                 MessagingConstants.EVENT_PAYMENT_SUCCEEDED,
                 MessagingConstants.EVENT_PAYMENT_FAILED,
                 MessagingConstants.EVENT_REFUND_COMPLETED ->
                    handlePaymentEvent(eventId, eventType, correlationId, payload);

            default -> {
                log.info("Acknowledging unhandled upstream eventType={} source={} routingKey={}",
                        eventType, sourceService, routingKey);
                yield "IGNORED_UNMAPPED_EVENT";
            }
        };
    }

    private String handleAccountRegistered(String eventId, String correlationId, JsonNode payload) {
        UUID userId = parseUuid(text(payload, "userId"));
        String email = text(payload, "email");
        if (!RecipientValidator.isValid(NotificationChannel.EMAIL, email)) {
            return "SKIPPED_INVALID_DESTINATION";
        }
        notificationService.enqueueFromEvent(
                eventId, userId, RecipientType.USER, email,
                NotificationChannel.EMAIL, NotificationCategory.TRANSACTIONAL, true,
                "ACCOUNT_REGISTERED_EMAIL",
                Map.of("recipientName", email, "status", firstNonBlank(text(payload, "status"), "ACTIVE")),
                correlationId
        );
        return "PROCESSED";
    }

    private String handleAuthTokenEmail(String eventId, String correlationId, JsonNode payload, String templateCode) {
        UUID userId = parseUuid(text(payload, "userId"));
        String email = text(payload, "email");
        String token = text(payload, "token");
        String expiresAt = firstNonBlank(text(payload, "expiresAt"), "soon");
        if (!RecipientValidator.isValid(NotificationChannel.EMAIL, email) || token == null) {
            throw new IllegalArgumentException("Security verification/reset event missing required email or token");
        }
        Map<String, Object> vars = new HashMap<>();
        vars.put("recipientName", email);
        vars.put("token", token);
        vars.put("expiresAt", expiresAt);
        notificationService.enqueueFromEvent(
                eventId, userId, RecipientType.USER, email,
                NotificationChannel.EMAIL, NotificationCategory.SECURITY, true,
                templateCode, vars, correlationId
        );
        return "PROCESSED";
    }

    private String handleAccountStatusChanged(String eventId, String correlationId, JsonNode payload) {
        UUID userId = parseUuid(text(payload, "userId"));
        UpstreamDirectoryPort.RecipientContact contact = upstreamDirectoryPort.resolveUserContact(userId);
        if (contact == null || !RecipientValidator.isValid(NotificationChannel.EMAIL, contact.email())) {
            return "SKIPPED_UNRESOLVED_RECIPIENT";
        }
        Map<String, Object> vars = Map.of(
                "recipientName", firstNonBlank(contact.displayName(), contact.email()),
                "previousStatus", firstNonBlank(text(payload, "previousStatus"), "UNKNOWN"),
                "newStatus", firstNonBlank(text(payload, "newStatus"), "UPDATED"),
                "reason", firstNonBlank(text(payload, "reason"), "Account status changed")
        );
        notificationService.enqueueFromEvent(
                eventId, userId, RecipientType.USER, contact.email(),
                NotificationChannel.EMAIL, NotificationCategory.SECURITY, true,
                "ACCOUNT_STATUS_CHANGED_EMAIL", vars, correlationId
        );
        return "PROCESSED";
    }

    private String handleUserProfileLifecycle(
            String eventId,
            String correlationId,
            JsonNode payload,
            String action,
            String reason
    ) {
        UUID userId = parseUuid(text(payload, "userId"));
        UpstreamDirectoryPort.RecipientContact contact = upstreamDirectoryPort.resolveUserContact(userId);
        if (contact == null || !RecipientValidator.isValid(NotificationChannel.EMAIL, contact.email())) {
            return "SKIPPED_UNRESOLVED_RECIPIENT";
        }
        notificationService.enqueueFromEvent(
                eventId, userId, RecipientType.USER, contact.email(),
                NotificationChannel.EMAIL, NotificationCategory.TRANSACTIONAL, false,
                "USER_PROFILE_STATUS_EMAIL",
                Map.of(
                        "recipientName", firstNonBlank(contact.displayName(), contact.email()),
                        "action", action,
                        "reason", reason
                ),
                correlationId
        );
        return "PROCESSED";
    }

    private String handleEmployeeLifecycle(String eventId, String eventType, String correlationId, JsonNode payload) {
        UUID employeeId = parseUuid(text(payload, "employeeId"));
        UUID authUserId = parseUuid(text(payload, "authUserId"));
        String workEmail = text(payload, "workEmail");
        String fullName = text(payload, "fullName");

        if (workEmail == null || fullName == null) {
            UpstreamDirectoryPort.RecipientContact contact = upstreamDirectoryPort.resolveEmployeeContact(employeeId);
            if (contact == null && authUserId != null) {
                contact = upstreamDirectoryPort.resolveUserContact(authUserId);
            }
            if (contact != null) {
                workEmail = firstNonBlank(workEmail, contact.email());
                fullName = firstNonBlank(fullName, contact.displayName());
                if (authUserId == null) {
                    authUserId = contact.recipientUserId();
                }
            }
        }
        if (!RecipientValidator.isValid(NotificationChannel.EMAIL, workEmail)) {
            return "SKIPPED_UNRESOLVED_RECIPIENT";
        }
        notificationService.enqueueFromEvent(
                eventId,
                authUserId != null ? authUserId : employeeId,
                RecipientType.EMPLOYEE,
                workEmail,
                NotificationChannel.EMAIL,
                NotificationCategory.TRANSACTIONAL,
                MessagingConstants.EVENT_EMPLOYEE_DEACTIVATED.equals(eventType)
                        || MessagingConstants.EVENT_EMPLOYEE_DELETED.equals(eventType),
                "EMPLOYEE_LIFECYCLE_EMAIL",
                Map.of(
                        "fullName", firstNonBlank(fullName, "Team Member"),
                        "employeeCode", firstNonBlank(text(payload, "employeeCode"), "N/A"),
                        "eventSummary", eventType,
                        "employmentStatus", firstNonBlank(text(payload, "employmentStatus"), "UPDATED")
                ),
                correlationId
        );
        return "PROCESSED";
    }

    private String handleCustomerLifecycle(String eventId, String eventType, String correlationId, JsonNode payload) {
        UUID customerId = parseUuid(text(payload, "customerId"));
        UUID authUserId = parseUuid(text(payload, "authUserId"));
        UpstreamDirectoryPort.RecipientContact contact = upstreamDirectoryPort.resolveCustomerContact(customerId);
        if (contact == null && authUserId != null) {
            contact = upstreamDirectoryPort.resolveUserContact(authUserId);
        }
        String email = contact != null ? firstNonBlank(contact.email(), text(payload, "email")) : text(payload, "email");
        if (!RecipientValidator.isValid(NotificationChannel.EMAIL, email)) {
            return "SKIPPED_UNRESOLVED_RECIPIENT";
        }
        String displayName = firstNonBlank(
                text(payload, "fullName"),
                contact != null ? contact.displayName() : null,
                "Customer"
        );
        UUID ownerId = authUserId != null
                ? authUserId
                : (contact != null && contact.recipientUserId() != null ? contact.recipientUserId() : customerId);
        notificationService.enqueueFromEvent(
                eventId,
                ownerId,
                RecipientType.CUSTOMER,
                email,
                NotificationChannel.EMAIL,
                NotificationCategory.TRANSACTIONAL,
                MessagingConstants.EVENT_CUSTOMER_SUSPENDED.equals(eventType)
                        || MessagingConstants.EVENT_CUSTOMER_DEACTIVATED.equals(eventType),
                "CUSTOMER_LIFECYCLE_EMAIL",
                Map.of(
                        "fullName", displayName,
                        "customerCode", firstNonBlank(text(payload, "customerCode"), "N/A"),
                        "eventSummary", eventType,
                        "status", firstNonBlank(text(payload, "status"), "ACTIVE")
                ),
                correlationId
        );
        return "PROCESSED";
    }

    private String handleBookingLifecycle(
            String eventId,
            String correlationId,
            JsonNode payload,
            String summary,
            String bookingId,
            String orderId,
            String details,
            boolean sendSmsIfAvailable
    ) {
        UUID customerId = parseUuid(text(payload, "customerId"));
        UpstreamDirectoryPort.RecipientContact contact = upstreamDirectoryPort.resolveCustomerContact(customerId);
        if (contact == null) {
            return "SKIPPED_UNRESOLVED_RECIPIENT";
        }
        UUID ownerId = contact.recipientUserId() != null ? contact.recipientUserId() : customerId;
        String email = contact.email();
        boolean dispatched = false;
        if (RecipientValidator.isValid(NotificationChannel.EMAIL, email)) {
            notificationService.enqueueFromEvent(
                    eventId,
                    ownerId,
                    RecipientType.CUSTOMER,
                    email,
                    NotificationChannel.EMAIL,
                    NotificationCategory.ORDER,
                    false,
                    "BOOKING_LIFECYCLE_EMAIL",
                    Map.of(
                            "recipientName", firstNonBlank(contact.displayName(), "Customer"),
                            "bookingId", bookingId,
                            "orderId", orderId,
                            "eventSummary", summary,
                            "details", details
                    ),
                    correlationId
            );
            dispatched = true;
        }
        if (sendSmsIfAvailable && RecipientValidator.isValid(NotificationChannel.SMS, contact.phoneNumber())) {
            notificationService.enqueueFromEvent(
                    eventId + ":sms",
                    ownerId,
                    RecipientType.CUSTOMER,
                    contact.phoneNumber(),
                    NotificationChannel.SMS,
                    NotificationCategory.ORDER,
                    false,
                    "BOOKING_CONFIRMED_SMS",
                    Map.of("bookingId", bookingId, "orderId", orderId),
                    correlationId
            );
            dispatched = true;
        }
        return dispatched ? "PROCESSED" : "SKIPPED_UNRESOLVED_RECIPIENT";
    }

    private String handleOrderAssigned(String eventId, String correlationId, JsonNode payload) {
        UUID providerId = parseUuid(text(payload, "providerId"));
        if (providerId == null) {
            return "SKIPPED_UNRESOLVED_RECIPIENT";
        }
        UpstreamDirectoryPort.RecipientContact contact = upstreamDirectoryPort.resolveEmployeeContact(providerId);
        if (contact == null) {
            contact = upstreamDirectoryPort.resolveUserContact(providerId);
        }
        if (contact == null || !RecipientValidator.isValid(NotificationChannel.EMAIL, contact.email())) {
            return "SKIPPED_UNRESOLVED_RECIPIENT";
        }
        notificationService.enqueueFromEvent(
                eventId,
                contact.recipientUserId() != null ? contact.recipientUserId() : providerId,
                RecipientType.EMPLOYEE,
                contact.email(),
                NotificationChannel.EMAIL,
                NotificationCategory.ORDER,
                false,
                "ORDER_STATUS_EMAIL",
                Map.of(
                        "recipientName", firstNonBlank(contact.displayName(), "Provider"),
                        "orderNumber", firstNonBlank(text(payload, "orderNumber"), "N/A"),
                        "eventSummary", "New order assigned",
                        "previousStatus", "CONFIRMED",
                        "newStatus", "ASSIGNED",
                        "reason", "Assignment ID " + firstNonBlank(text(payload, "assignmentId"), "N/A")
                ),
                correlationId
        );
        return "PROCESSED";
    }

    private String handleOrderStatusChanged(String eventId, String correlationId, JsonNode payload) {
        UUID customerId = parseUuid(text(payload, "customerId"));
        UpstreamDirectoryPort.RecipientContact contact = upstreamDirectoryPort.resolveCustomerContact(customerId);
        if (contact == null || !RecipientValidator.isValid(NotificationChannel.EMAIL, contact.email())) {
            return "SKIPPED_UNRESOLVED_RECIPIENT";
        }
        notificationService.enqueueFromEvent(
                eventId,
                contact.recipientUserId() != null ? contact.recipientUserId() : customerId,
                RecipientType.CUSTOMER,
                contact.email(),
                NotificationChannel.EMAIL,
                NotificationCategory.ORDER,
                false,
                "ORDER_STATUS_EMAIL",
                Map.of(
                        "recipientName", firstNonBlank(contact.displayName(), "Customer"),
                        "orderNumber", firstNonBlank(text(payload, "orderNumber"), "N/A"),
                        "eventSummary", "Order status updated",
                        "previousStatus", firstNonBlank(text(payload, "previousStatus"), "N/A"),
                        "newStatus", firstNonBlank(text(payload, "newStatus"), "UPDATED"),
                        "reason", firstNonBlank(text(payload, "reason"), "Status transition")
                ),
                correlationId
        );
        return "PROCESSED";
    }

    private String handlePaymentEvent(String eventId, String eventType, String correlationId, JsonNode payload) {
        UUID customerId = parseUuid(text(payload, "customerId"));
        UpstreamDirectoryPort.RecipientContact contact = upstreamDirectoryPort.resolveCustomerContact(customerId);
        if (contact == null || !RecipientValidator.isValid(NotificationChannel.EMAIL, contact.email())) {
            return "SKIPPED_UNRESOLVED_RECIPIENT";
        }
        boolean mandatory = MessagingConstants.EVENT_PAYMENT_SUCCEEDED.equals(eventType)
                || MessagingConstants.EVENT_PAYMENT_FAILED.equals(eventType)
                || MessagingConstants.EVENT_REFUND_COMPLETED.equals(eventType);

        notificationService.enqueueFromEvent(
                eventId,
                contact.recipientUserId() != null ? contact.recipientUserId() : customerId,
                RecipientType.CUSTOMER,
                contact.email(),
                NotificationChannel.EMAIL,
                NotificationCategory.PAYMENT,
                mandatory,
                "PAYMENT_STATUS_EMAIL",
                Map.of(
                        "recipientName", firstNonBlank(contact.displayName(), "Customer"),
                        "paymentReference", firstNonBlank(text(payload, "paymentReference"), "N/A"),
                        "orderId", firstNonBlank(text(payload, "orderId"), "N/A"),
                        "amount", firstNonBlank(text(payload, "amount"), "0.00"),
                        "currency", firstNonBlank(text(payload, "currency"), "INR"),
                        "status", firstNonBlank(text(payload, "status"), eventType),
                        "refundedAmount", firstNonBlank(text(payload, "refundedAmount"), "0.00")
                ),
                correlationId
        );
        return "PROCESSED";
    }

    private String redactTokens(String payload) {
        String redacted = TOKEN_FIELD_PATTERN.matcher(payload).replaceAll("$1[REDACTED]$2");
        return SensitiveDataRedactor.sanitizeErrorMessage(redacted, 4000);
    }

    private String text(JsonNode node, String field) {
        if (node == null || !node.has(field) || node.get(field).isNull()) {
            return null;
        }
        String value = node.get(field).asString();
        return (value == null || value.isBlank()) ? null : value.trim();
    }

    private UUID parseUuid(String raw) {
        if (raw == null) return null;
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private String firstNonBlank(String... candidates) {
        for (String c : candidates) {
            if (c != null && !c.isBlank()) return c;
        }
        return null;
    }
}
