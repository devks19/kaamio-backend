package com.user.main.features.contact.api.controller;

import com.user.main.features.contact.api.dto.request.PatchUserPreferencesRequest;
import com.user.main.features.contact.api.dto.request.UpdateUserContactRequest;
import com.user.main.features.contact.api.dto.request.UpdateUserPreferencesRequest;
import com.user.main.features.contact.api.dto.response.UserContactResponse;
import com.user.main.features.contact.api.dto.response.UserPreferencesResponse;
import com.user.main.features.contact.application.service.UserContactService;
import com.user.main.features.contact.application.service.UserPreferencesService;
import com.user.main.infrastructure.security.AuthenticatedUser;
import com.user.main.shared.response.ApiResponse;
import com.user.main.shared.response.ResponseFactory;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/users/me")
@RequiredArgsConstructor
@Tag(name = "User Contact & Preferences", description = "Self-service contact details, regional settings, notification channel preferences, and visibility settings.")
@SecurityRequirement(name = "bearerAuth")
public class UserContactController {

    private final UserContactService contactService;
    private final UserPreferencesService preferencesService;
    private final ResponseFactory responseFactory;

    @GetMapping("/contact")
    @PreAuthorize("@authz.isAuthenticatedUser(authentication)")
    @Operation(summary = "Get current user's contact details", description = "Returns primary and secondary contact channels and location fields for the authenticated user.")
    public ResponseEntity<ApiResponse<UserContactResponse>> getMyContact(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            HttpServletRequest httpRequest
    ) {
        UserContactResponse response = contactService.getMyContact(currentUser);
        return responseFactory.ok("User contact retrieved successfully", response, httpRequest);
    }

    @PutMapping("/contact")
    @PreAuthorize("@authz.isAuthenticatedUser(authentication)")
    @Operation(summary = "Update current user's contact details", description = "Updates phone numbers, secondary email, preferred contact channel, and city/region with optimistic locking support.")
    public ResponseEntity<ApiResponse<UserContactResponse>> updateMyContact(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @Valid @RequestBody UpdateUserContactRequest request,
            HttpServletRequest httpRequest
    ) {
        UserContactResponse response = contactService.updateMyContact(currentUser, request);
        return responseFactory.ok("User contact updated successfully", response, httpRequest);
    }

    @GetMapping("/preferences")
    @PreAuthorize("@authz.isAuthenticatedUser(authentication)")
    @Operation(summary = "Get current user's preferences", description = "Returns language, timezone, currency, notification toggles, and privacy flags.")
    public ResponseEntity<ApiResponse<UserPreferencesResponse>> getMyPreferences(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            HttpServletRequest httpRequest
    ) {
        UserPreferencesResponse response = preferencesService.getMyPreferences(currentUser);
        return responseFactory.ok("User preferences retrieved successfully", response, httpRequest);
    }

    @PutMapping("/preferences")
    @PreAuthorize("@authz.isAuthenticatedUser(authentication)")
    @Operation(summary = "Replace current user's preferences", description = "Full replacement of locale, currency, notification preferences, and privacy visibility flags.")
    public ResponseEntity<ApiResponse<UserPreferencesResponse>> updateMyPreferences(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @Valid @RequestBody UpdateUserPreferencesRequest request,
            HttpServletRequest httpRequest
    ) {
        UserPreferencesResponse response = preferencesService.updateMyPreferences(currentUser, request);
        return responseFactory.ok("User preferences updated successfully", response, httpRequest);
    }

    @PatchMapping("/preferences")
    @PreAuthorize("@authz.isAuthenticatedUser(authentication)")
    @Operation(summary = "Partially update current user's preferences", description = "Applies partial preference changes for non-null request fields.")
    public ResponseEntity<ApiResponse<UserPreferencesResponse>> patchMyPreferences(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @Valid @RequestBody PatchUserPreferencesRequest request,
            HttpServletRequest httpRequest
    ) {
        UserPreferencesResponse response = preferencesService.patchMyPreferences(currentUser, request);
        return responseFactory.ok("User preferences updated successfully", response, httpRequest);
    }
}
