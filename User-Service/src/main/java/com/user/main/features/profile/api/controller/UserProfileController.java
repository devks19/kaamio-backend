package com.user.main.features.profile.api.controller;

import com.user.main.features.profile.api.dto.request.CreateUserProfileRequest;
import com.user.main.features.profile.api.dto.request.PatchUserProfileRequest;
import com.user.main.features.profile.api.dto.request.UpdateUserProfileRequest;
import com.user.main.features.profile.api.dto.response.PublicUserProfileResponse;
import com.user.main.features.profile.api.dto.response.UserProfileResponse;
import com.user.main.features.profile.api.dto.response.UserProfileSummaryResponse;
import com.user.main.features.profile.application.service.UserProfileService;
import com.user.main.features.profile.domain.enums.AccountLifecycleState;
import com.user.main.features.profile.domain.enums.ProfileStatus;
import com.user.main.infrastructure.security.AuthenticatedUser;
import com.user.main.shared.response.ApiResponse;
import com.user.main.shared.response.ResponseFactory;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/users")
@RequiredArgsConstructor
@Tag(name = "User Profiles", description = "Self-service and administrative user profile management and lifecycle operations.")
@SecurityRequirement(name = "bearerAuth")
public class UserProfileController {

    private final UserProfileService userProfileService;
    private final ResponseFactory responseFactory;

    @PostMapping
    @PreAuthorize("@authz.isAuthenticatedUser(authentication)")
    @Operation(summary = "Create current user's profile", description = "Creates a user profile bound to the authenticated user identity (if not already created by event ingestion).")
    public ResponseEntity<ApiResponse<UserProfileResponse>> createProfile(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @Valid @RequestBody CreateUserProfileRequest request,
            HttpServletRequest httpRequest
    ) {
        UserProfileResponse created = userProfileService.createProfile(currentUser, request);
        return responseFactory.created("User profile created successfully", created, httpRequest);
    }

    @GetMapping("/me")
    @PreAuthorize("@authz.isAuthenticatedUser(authentication)")
    @Operation(summary = "Get current authenticated user's profile", description = "Retrieves full profile fields and profile completion metrics for the caller.")
    public ResponseEntity<ApiResponse<UserProfileResponse>> getMyProfile(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            HttpServletRequest httpRequest
    ) {
        UserProfileResponse profile = userProfileService.getMyProfile(currentUser);
        return responseFactory.ok("User profile retrieved successfully", profile, httpRequest);
    }

    @PutMapping("/me")
    @PreAuthorize("@authz.isAuthenticatedUser(authentication)")
    @Operation(summary = "Replace current user's profile", description = "Full profile update requiring mandatory fields and supporting optimistic locking via `expectedVersion`.")
    public ResponseEntity<ApiResponse<UserProfileResponse>> updateMyProfile(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @Valid @RequestBody UpdateUserProfileRequest request,
            HttpServletRequest httpRequest
    ) {
        UserProfileResponse updated = userProfileService.updateMyProfile(currentUser, request);
        return responseFactory.ok("User profile updated successfully", updated, httpRequest);
    }

    @PatchMapping("/me")
    @PreAuthorize("@authz.isAuthenticatedUser(authentication)")
    @Operation(summary = "Partially update current user's profile", description = "Applies non-null profile updates for the authenticated user.")
    public ResponseEntity<ApiResponse<UserProfileResponse>> patchMyProfile(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @Valid @RequestBody PatchUserProfileRequest request,
            HttpServletRequest httpRequest
    ) {
        UserProfileResponse updated = userProfileService.patchMyProfile(currentUser, request);
        return responseFactory.ok("User profile updated successfully", updated, httpRequest);
    }

    @DeleteMapping("/me")
    @PreAuthorize("@authz.isAuthenticatedUser(authentication)")
    @Operation(summary = "Deactivate current user's profile", description = "Soft-deactivates the authenticated user's profile and returns HTTP 204.")
    public ResponseEntity<Void> deactivateMyProfile(
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        userProfileService.deactivateMyProfile(currentUser);
        return responseFactory.noContent();
    }

    @GetMapping
    @PreAuthorize("@authz.hasPermission(authentication, 'user:profile:read')")
    @Operation(summary = "List and search user profiles (paginated)", description = "Administrative paginated query filtered optionally by profile status, synced auth lifecycle state, and text search.")
    public ResponseEntity<ApiResponse<List<UserProfileSummaryResponse>>> listProfiles(
            @Parameter(description = "Filter by profile status") @RequestParam(required = false) ProfileStatus profileStatus,
            @Parameter(description = "Filter by synced Auth lifecycle state") @RequestParam(required = false) AccountLifecycleState accountStatus,
            @Parameter(description = "Case-insensitive search across name or email") @RequestParam(required = false) String search,
            @ParameterObject @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable,
            HttpServletRequest httpRequest
    ) {
        Page<UserProfileSummaryResponse> page = userProfileService.listProfiles(profileStatus, accountStatus, search, pageable);
        return responseFactory.paged("User profiles retrieved successfully", page, httpRequest);
    }

    @GetMapping("/{userId}")
    @PreAuthorize("@authz.canAccessUser(authentication, #userId, 'user:profile:read')")
    @Operation(summary = "Get user profile by user UUID", description = "Retrieves detailed profile information for self or authorized administrator.")
    public ResponseEntity<ApiResponse<UserProfileResponse>> getProfileByUserId(
            @Parameter(description = "User UUID") @PathVariable UUID userId,
            HttpServletRequest httpRequest
    ) {
        UserProfileResponse profile = userProfileService.getProfileByUserId(userId);
        return responseFactory.ok("User profile retrieved successfully", profile, httpRequest);
    }

    @GetMapping("/{userId}/public")
    @PreAuthorize("@authz.isAuthenticatedUser(authentication)")
    @Operation(summary = "Get visibility-filtered public profile", description = "Returns public profile fields respecting the user's ProfileVisibility and contact sharing preferences.")
    public ResponseEntity<ApiResponse<PublicUserProfileResponse>> getPublicProfile(
            @Parameter(description = "Target user UUID") @PathVariable UUID userId,
            @AuthenticationPrincipal AuthenticatedUser viewer,
            HttpServletRequest httpRequest
    ) {
        PublicUserProfileResponse profile = userProfileService.getPublicProfile(userId, viewer);
        return responseFactory.ok("Public user profile retrieved successfully", profile, httpRequest);
    }

    @PostMapping("/{userId}/activate")
    @PreAuthorize("@authz.hasPermission(authentication, 'user:profile:write')")
    @Operation(summary = "Activate a user profile", description = "Administrative reactivation of a deactivated user profile.")
    public ResponseEntity<ApiResponse<UserProfileResponse>> activateProfile(
            @Parameter(description = "Target user UUID") @PathVariable UUID userId,
            HttpServletRequest httpRequest
    ) {
        UserProfileResponse response = userProfileService.activateProfile(userId);
        return responseFactory.ok("User profile activated successfully", response, httpRequest);
    }

    @PostMapping("/{userId}/deactivate")
    @PreAuthorize("@authz.hasPermission(authentication, 'user:profile:write')")
    @Operation(summary = "Deactivate a user profile", description = "Administrative deactivation of a user profile.")
    public ResponseEntity<ApiResponse<UserProfileResponse>> deactivateProfile(
            @Parameter(description = "Target user UUID") @PathVariable UUID userId,
            HttpServletRequest httpRequest
    ) {
        UserProfileResponse response = userProfileService.deactivateProfile(userId);
        return responseFactory.ok("User profile deactivated successfully", response, httpRequest);
    }
}
