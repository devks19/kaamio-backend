package com.notification.main.features.notification.api.controller;

import com.notification.main.features.notification.api.dto.request.SubmitNotificationRequest;
import com.notification.main.features.notification.api.dto.response.NotificationResponse;
import com.notification.main.features.notification.api.dto.response.NotificationStatusResponse;
import com.notification.main.features.notification.application.service.NotificationApplicationService;
import com.notification.main.features.notification.application.service.NotificationDeliveryService;
import com.notification.main.features.notification.domain.enums.DeliveryStatus;
import com.notification.main.features.notification.domain.enums.NotificationCategory;
import com.notification.main.features.notification.domain.enums.NotificationChannel;
import com.notification.main.shared.constants.SecurityConstants;
import com.notification.main.shared.response.ApiResponse;
import com.notification.main.shared.response.ResponseFactory;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationApplicationService notificationService;
    private final NotificationDeliveryService deliveryService;
    private final ResponseFactory responseFactory;

    @PostMapping
    @PreAuthorize("@authz.hasPermission(authentication, T(com.notification.main.shared.constants.SecurityConstants).PERMISSION_NOTIFICATION_SEND)")
    public ResponseEntity<ApiResponse<NotificationResponse>> submitNotification(
            @RequestHeader(value = SecurityConstants.HEADER_IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            Authentication authentication,
            @Valid @RequestBody SubmitNotificationRequest body,
            HttpServletRequest request
    ) {
        NotificationResponse response = notificationService.submitNotification(body, idempotencyKey, authentication);
        String message = response.status() == DeliveryStatus.CANCELLED
                ? "Notification suppressed according to user preference"
                : "Notification accepted for processing";
        return responseFactory.created(message, response, request);
    }

    @GetMapping
    @PreAuthorize("@authz.isAuthenticatedUser(authentication) or hasAuthority('INTERNAL_SERVICE')")
    public ResponseEntity<ApiResponse<List<NotificationResponse>>> listNotifications(
            @RequestParam(required = false) UUID recipientUserId,
            @RequestParam(required = false) NotificationChannel channel,
            @RequestParam(required = false) NotificationCategory category,
            @RequestParam(required = false) DeliveryStatus status,
            Pageable pageable,
            Authentication authentication,
            HttpServletRequest request
    ) {
        Page<NotificationResponse> page = notificationService.listNotifications(
                recipientUserId, channel, category, status, pageable, authentication
        );
        return responseFactory.paged("Notifications retrieved successfully", page, request);
    }

    @GetMapping("/failed")
    @PreAuthorize("@authz.hasPermission(authentication, T(com.notification.main.shared.constants.SecurityConstants).PERMISSION_NOTIFICATION_OPS_READ)")
    public ResponseEntity<ApiResponse<List<NotificationResponse>>> listFailedNotifications(
            @RequestParam(required = false) NotificationChannel channel,
            Pageable pageable,
            HttpServletRequest request
    ) {
        Page<NotificationResponse> page = notificationService.listFailedNotifications(channel, pageable);
        return responseFactory.paged("Failed notifications retrieved successfully", page, request);
    }

    @GetMapping("/{notificationId}")
    @PreAuthorize("@authz.canAccessNotification(authentication, #notificationId, T(com.notification.main.shared.constants.SecurityConstants).PERMISSION_NOTIFICATION_READ)")
    public ResponseEntity<ApiResponse<NotificationResponse>> getNotification(
            @PathVariable UUID notificationId,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Notification details retrieved successfully",
                notificationService.getNotification(notificationId),
                request
        );
    }

    @GetMapping("/{notificationId}/status")
    @PreAuthorize("@authz.canAccessNotification(authentication, #notificationId, T(com.notification.main.shared.constants.SecurityConstants).PERMISSION_NOTIFICATION_READ)")
    public ResponseEntity<ApiResponse<NotificationStatusResponse>> getNotificationStatus(
            @PathVariable UUID notificationId,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Notification delivery status retrieved successfully",
                notificationService.getNotificationStatus(notificationId),
                request
        );
    }

    @PostMapping("/{notificationId}/cancel")
    @PreAuthorize("@authz.canAccessNotification(authentication, #notificationId, T(com.notification.main.shared.constants.SecurityConstants).PERMISSION_NOTIFICATION_WRITE)")
    public ResponseEntity<ApiResponse<NotificationStatusResponse>> cancelNotification(
            @PathVariable UUID notificationId,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Notification cancelled successfully",
                notificationService.cancelNotification(notificationId),
                request
        );
    }

    @PostMapping("/{notificationId}/retry")
    @PreAuthorize("@authz.hasPermission(authentication, T(com.notification.main.shared.constants.SecurityConstants).PERMISSION_NOTIFICATION_OPS_RETRY)")
    public ResponseEntity<ApiResponse<NotificationStatusResponse>> retryNotification(
            @PathVariable UUID notificationId,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Notification scheduled for manual retry",
                notificationService.scheduleManualRetry(notificationId),
                request
        );
    }

    @PostMapping("/process-due")
    @PreAuthorize("@authz.hasPermission(authentication, T(com.notification.main.shared.constants.SecurityConstants).PERMISSION_NOTIFICATION_OPS_RETRY)")
    public ResponseEntity<ApiResponse<Map<String, Integer>>> processDueNotifications(HttpServletRequest request) {
        int processed = deliveryService.processDueNotifications();
        return responseFactory.ok(
                "Due notification batch processed successfully",
                Map.of("processedCount", processed),
                request
        );
    }
}
