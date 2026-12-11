package com.notification.main.features.preference.api.controller;

import com.notification.main.features.preference.api.dto.request.UpdatePreferencesRequest;
import com.notification.main.features.preference.api.dto.response.NotificationPreferenceResponse;
import com.notification.main.features.preference.application.service.NotificationPreferenceService;
import com.notification.main.infrastructure.security.AuthenticatedUser;
import com.notification.main.shared.response.ApiResponse;
import com.notification.main.shared.response.ResponseFactory;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/notification-preferences")
@RequiredArgsConstructor
public class NotificationPreferenceController {

    private final NotificationPreferenceService preferenceService;
    private final ResponseFactory responseFactory;

    @GetMapping("/me")
    @PreAuthorize("@authz.isAuthenticatedUser(authentication)")
    public ResponseEntity<ApiResponse<NotificationPreferenceResponse.UserPreferenceMatrixResponse>> getMyPreferences(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Notification preferences retrieved successfully",
                preferenceService.getPreferences(currentUser.userId()),
                request
        );
    }

    @PutMapping("/me")
    @PreAuthorize("@authz.isAuthenticatedUser(authentication)")
    public ResponseEntity<ApiResponse<NotificationPreferenceResponse.UserPreferenceMatrixResponse>> updateMyPreferences(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @Valid @RequestBody UpdatePreferencesRequest body,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Notification preferences updated successfully",
                preferenceService.updatePreferences(currentUser.userId(), body),
                request
        );
    }

    @GetMapping("/users/{userId}")
    @PreAuthorize("@authz.canAccessUser(authentication, #userId, T(com.notification.main.shared.constants.SecurityConstants).PERMISSION_PREFERENCE_READ)")
    public ResponseEntity<ApiResponse<NotificationPreferenceResponse.UserPreferenceMatrixResponse>> getUserPreferences(
            @PathVariable UUID userId,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Notification preferences retrieved successfully",
                preferenceService.getPreferences(userId),
                request
        );
    }

    @PutMapping("/users/{userId}")
    @PreAuthorize("@authz.canAccessUser(authentication, #userId, T(com.notification.main.shared.constants.SecurityConstants).PERMISSION_PREFERENCE_WRITE)")
    public ResponseEntity<ApiResponse<NotificationPreferenceResponse.UserPreferenceMatrixResponse>> updateUserPreferences(
            @PathVariable UUID userId,
            @Valid @RequestBody UpdatePreferencesRequest body,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Notification preferences updated successfully",
                preferenceService.updatePreferences(userId, body),
                request
        );
    }
}
