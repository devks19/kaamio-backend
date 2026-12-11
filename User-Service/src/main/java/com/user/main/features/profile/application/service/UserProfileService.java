package com.user.main.features.profile.application.service;

import com.user.main.features.contact.domain.enums.ContactChannel;
import com.user.main.features.contact.domain.enums.DigestFrequency;
import com.user.main.features.contact.infrastructure.persistence.entity.UserContactEntity;
import com.user.main.features.contact.infrastructure.persistence.entity.UserPreferenceEntity;
import com.user.main.features.contact.infrastructure.persistence.repository.JpaUserContactRepository;
import com.user.main.features.contact.infrastructure.persistence.repository.JpaUserPreferenceRepository;
import com.user.main.features.lifecycle.application.service.UserOutboxService;
import com.user.main.features.profile.api.dto.request.CreateUserProfileRequest;
import com.user.main.features.profile.api.dto.request.PatchUserProfileRequest;
import com.user.main.features.profile.api.dto.request.UpdateUserProfileRequest;
import com.user.main.features.profile.api.dto.response.PublicUserProfileResponse;
import com.user.main.features.profile.api.dto.response.UserProfileResponse;
import com.user.main.features.profile.api.dto.response.UserProfileSummaryResponse;
import com.user.main.features.profile.application.port.out.AuthAccountClientPort;
import com.user.main.features.profile.domain.enums.AccountLifecycleState;
import com.user.main.features.profile.domain.enums.ProfileStatus;
import com.user.main.features.profile.domain.enums.ProfileVisibility;
import com.user.main.features.profile.domain.service.ProfileCompletionEvaluator;
import com.user.main.features.profile.infrastructure.persistence.entity.UserProfileEntity;
import com.user.main.features.profile.infrastructure.persistence.repository.JpaUserProfileRepository;
import com.user.main.infrastructure.cache.TwoLevelCacheService;
import com.user.main.infrastructure.config.UserProperties;
import com.user.main.infrastructure.security.AuthenticatedUser;
import com.user.main.shared.constants.CacheConstants;
import com.user.main.shared.constants.MessagingConstants;
import com.user.main.shared.constants.SecurityConstants;
import com.user.main.shared.exception.ConflictException;
import com.user.main.shared.exception.ErrorCode;
import com.user.main.shared.exception.ForbiddenOperationException;
import com.user.main.shared.exception.ResourceNotFoundException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class UserProfileService {

    private final JpaUserProfileRepository profileRepository;
    private final JpaUserContactRepository contactRepository;
    private final JpaUserPreferenceRepository preferenceRepository;
    private final AuthAccountClientPort authAccountClientPort;
    private final UserOutboxService outboxService;
    private final TwoLevelCacheService cacheService;
    private final UserProperties userProperties;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    public UserProfileService(
            JpaUserProfileRepository profileRepository,
            JpaUserContactRepository contactRepository,
            JpaUserPreferenceRepository preferenceRepository,
            AuthAccountClientPort authAccountClientPort,
            UserOutboxService outboxService,
            TwoLevelCacheService cacheService,
            UserProperties userProperties,
            TransactionTemplate transactionTemplate,
            Clock clock
    ) {
        this.profileRepository = profileRepository;
        this.contactRepository = contactRepository;
        this.preferenceRepository = preferenceRepository;
        this.authAccountClientPort = authAccountClientPort;
        this.outboxService = outboxService;
        this.cacheService = cacheService;
        this.userProperties = userProperties;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
    }

    /**
     * Queries Auth Service outside any database transaction, then persists the new
     * profile atomically so database connections are never held across remote HTTP calls.
     */
    public UserProfileResponse createProfile(AuthenticatedUser currentUser, CreateUserProfileRequest request) {
        Optional<AuthAccountClientPort.AuthAccountStatusSnapshot> remoteStatus =
                authAccountClientPort.fetchAccountStatus(currentUser.userId());

        AccountLifecycleState initialAccountState = AccountLifecycleState.ACTIVE;
        boolean emailVerified = true;
        String email = currentUser.email();

        if (remoteStatus.isPresent()) {
            AuthAccountClientPort.AuthAccountStatusSnapshot snap = remoteStatus.get();
            initialAccountState = parseAccountState(snap.status(), AccountLifecycleState.ACTIVE);
            emailVerified = snap.emailVerified();
            if (snap.email() != null && !snap.email().isBlank()) {
                email = snap.email();
            }
            enforceAccountEligible(initialAccountState);
        }

        final AccountLifecycleState finalState = initialAccountState;
        final boolean finalEmailVerified = emailVerified;
        final String finalEmail = normalizeEmail(email);

        try {
            UserProfileResponse created = transactionTemplate.execute(status -> {
                if (profileRepository.existsByAuthUserId(currentUser.userId())) {
                    throw new ConflictException(ErrorCode.PROFILE_ALREADY_EXISTS, "User profile already exists");
                }
                Instant now = clock.instant();
                String firstName = request.firstName().trim();
                String lastName = request.lastName().trim();
                String displayName = (request.displayName() != null && !request.displayName().isBlank())
                        ? request.displayName().trim()
                        : firstName + " " + lastName;
                String avatarUrl = trimToNull(request.avatarUrl());
                String bio = trimToNull(request.bio());

                UserProfileEntity entity = new UserProfileEntity();
                entity.setId(UUID.randomUUID());
                entity.setAuthUserId(currentUser.userId());
                entity.setPrimaryEmail(finalEmail);
                entity.setFirstName(firstName);
                entity.setLastName(lastName);
                entity.setDisplayName(displayName);
                entity.setDateOfBirth(request.dateOfBirth());
                entity.setAvatarUrl(avatarUrl);
                entity.setBio(bio);
                entity.setAccountStatus(finalState);
                entity.setEmailVerified(finalEmailVerified);
                entity.setProfileStatus(ProfileStatus.ACTIVE);
                entity.setVisibility(request.visibility() != null ? request.visibility() : ProfileVisibility.PUBLIC);

                ProfileCompletionEvaluator.CompletionResult completion = ProfileCompletionEvaluator.evaluate(
                        firstName, lastName, displayName, request.dateOfBirth(), bio, avatarUrl, null, null
                );
                entity.setProfileCompleted(completion.completed());
                entity.setCompletionPercentage(completion.percentage());
                entity.setCreatedAt(now);
                entity.setUpdatedAt(now);

                profileRepository.saveAndFlush(entity);
                createDefaultContactAndPreferences(entity.getId(), now);

                outboxService.enqueue(
                        "UserProfile",
                        currentUser.userId(),
                        MessagingConstants.EVENT_USER_PROFILE_CREATED,
                        MessagingConstants.ROUTING_USER_PROFILE_CREATED,
                        Map.of(
                                "userId", currentUser.userId(),
                                "displayName", displayName,
                                "profileStatus", entity.getProfileStatus().name()
                        )
                );
                return toResponse(entity);
            });
            if (created != null) {
                cacheProfile(created);
            }
            return created;
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException(ErrorCode.PROFILE_ALREADY_EXISTS, "User profile already exists");
        }
    }

    @Transactional(readOnly = true)
    public UserProfileResponse getMyProfile(AuthenticatedUser currentUser) {
        UserProfileResponse profile = getCachedOrLoadProfile(currentUser.userId());
        if (profile.accountStatus() == AccountLifecycleState.DELETED) {
            throw new ForbiddenOperationException(ErrorCode.ACCOUNT_DEACTIVATED, "Account has been deleted");
        }
        return profile;
    }

    @Transactional(readOnly = true)
    public UserProfileResponse getProfileByUserId(UUID targetUserId) {
        return getCachedOrLoadProfile(targetUserId);
    }

    @Transactional(readOnly = true)
    public PublicUserProfileResponse getPublicProfile(UUID targetUserId, AuthenticatedUser viewer) {
        UserProfileEntity profile = findByAuthUserIdOrThrow(targetUserId);
        boolean isOwner = viewer != null && viewer.userId().equals(targetUserId);
        boolean isAdmin = viewer != null && (viewer.hasRole(SecurityConstants.ROLE_ADMIN) || viewer.hasRole(SecurityConstants.ROLE_SUPER_ADMIN));

        if (!isOwner && !isAdmin) {
            if (profile.getProfileStatus() != ProfileStatus.ACTIVE
                    || profile.getAccountStatus() == AccountLifecycleState.SUSPENDED
                    || profile.getAccountStatus() == AccountLifecycleState.DEACTIVATED
                    || profile.getAccountStatus() == AccountLifecycleState.DELETED) {
                throw new ResourceNotFoundException(ErrorCode.USER_NOT_FOUND, "User profile not found");
            }
            if (profile.getVisibility() == ProfileVisibility.PRIVATE) {
                throw new ForbiddenOperationException(ErrorCode.FORBIDDEN, "This user profile is private");
            }
            if (profile.getVisibility() == ProfileVisibility.PLATFORM_ONLY && viewer == null) {
                throw new ForbiddenOperationException(ErrorCode.FORBIDDEN, "Authentication required to view this profile");
            }
        }

        UserPreferenceEntity prefs = preferenceRepository.findById(profile.getId()).orElse(null);
        UserContactEntity contact = contactRepository.findById(profile.getId()).orElse(null);

        String visibleEmail = (prefs != null && prefs.isShowEmailPublicly()) ? profile.getPrimaryEmail() : null;
        String visiblePhone = (prefs != null && prefs.isShowPhonePublicly() && contact != null) ? contact.getPrimaryPhone() : null;

        return new PublicUserProfileResponse(
                profile.getAuthUserId(),
                profile.getDisplayName(),
                profile.getAvatarUrl(),
                profile.getBio(),
                visibleEmail,
                visiblePhone,
                profile.getVisibility()
        );
    }

    @Transactional
    public UserProfileResponse updateMyProfile(AuthenticatedUser currentUser, UpdateUserProfileRequest request) {
        UserProfileEntity profile = findForMutationOrThrow(currentUser.userId());
        checkExpectedVersion(request.expectedVersion(), profile.getVersion());

        profile.setFirstName(request.firstName().trim());
        profile.setLastName(request.lastName().trim());
        profile.setDisplayName(request.displayName().trim());
        profile.setDateOfBirth(request.dateOfBirth());
        profile.setAvatarUrl(trimToNull(request.avatarUrl()));
        profile.setBio(trimToNull(request.bio()));
        profile.setVisibility(request.visibility());

        return saveUpdatedProfileAndPublish(profile);
    }

    @Transactional
    public UserProfileResponse patchMyProfile(AuthenticatedUser currentUser, PatchUserProfileRequest request) {
        UserProfileEntity profile = findForMutationOrThrow(currentUser.userId());
        checkExpectedVersion(request.expectedVersion(), profile.getVersion());

        if (request.firstName() != null) {
            profile.setFirstName(request.firstName().trim());
        }
        if (request.lastName() != null) {
            profile.setLastName(request.lastName().trim());
        }
        if (request.displayName() != null) {
            profile.setDisplayName(request.displayName().trim());
        }
        if (request.dateOfBirth() != null) {
            profile.setDateOfBirth(request.dateOfBirth());
        }
        if (request.avatarUrl() != null) {
            profile.setAvatarUrl(trimToNull(request.avatarUrl()));
        }
        if (request.bio() != null) {
            profile.setBio(trimToNull(request.bio()));
        }
        if (request.visibility() != null) {
            profile.setVisibility(request.visibility());
        }

        return saveUpdatedProfileAndPublish(profile);
    }

    @Transactional
    public void deactivateMyProfile(AuthenticatedUser currentUser) {
        UserProfileEntity profile = findByAuthUserIdForUpdateOrThrow(currentUser.userId());
        if (profile.getProfileStatus() == ProfileStatus.DEACTIVATED) {
            return;
        }
        Instant now = clock.instant();
        profile.setProfileStatus(ProfileStatus.DEACTIVATED);
        profile.setUpdatedAt(now);
        profileRepository.saveAndFlush(profile);
        evictProfileCache(currentUser.userId());
        outboxService.enqueue(
                "UserProfile",
                currentUser.userId(),
                MessagingConstants.EVENT_USER_PROFILE_DEACTIVATED,
                MessagingConstants.ROUTING_USER_PROFILE_DEACTIVATED,
                Map.of("userId", currentUser.userId(), "reason", "SELF_DEACTIVATED")
        );
    }

    @Transactional(readOnly = true)
    public Page<UserProfileSummaryResponse> listProfiles(
            ProfileStatus profileStatus,
            AccountLifecycleState accountStatus,
            String search,
            Pageable pageable
    ) {
        boolean hasSearch = search != null && !search.isBlank();
        String searchPattern = hasSearch ? "%" + search.trim().toLowerCase(Locale.ROOT) + "%" : "";
        return profileRepository.searchProfileSummaries(profileStatus, accountStatus, hasSearch, searchPattern, pageable);
    }

    @Transactional
    public UserProfileResponse activateProfile(UUID targetUserId) {
        UserProfileEntity profile = findByAuthUserIdForUpdateOrThrow(targetUserId);
        if (profile.getAccountStatus() == AccountLifecycleState.SUSPENDED
                || profile.getAccountStatus() == AccountLifecycleState.DEACTIVATED
                || profile.getAccountStatus() == AccountLifecycleState.DELETED) {
            throw new ConflictException(
                    ErrorCode.INVALID_PROFILE_STATE,
                    "Cannot activate profile while Auth account status is " + profile.getAccountStatus()
            );
        }
        if (profile.getProfileStatus() == ProfileStatus.ACTIVE) {
            throw new ConflictException(ErrorCode.INVALID_PROFILE_STATE, "User profile is already active");
        }
        Instant now = clock.instant();
        profile.setProfileStatus(ProfileStatus.ACTIVE);
        profile.setUpdatedAt(now);
        UserProfileEntity saved = profileRepository.saveAndFlush(profile);
        UserProfileResponse response = toResponse(saved);
        cacheProfile(response);
        outboxService.enqueue(
                "UserProfile",
                targetUserId,
                MessagingConstants.EVENT_USER_PROFILE_ACTIVATED,
                MessagingConstants.ROUTING_USER_PROFILE_ACTIVATED,
                Map.of("userId", targetUserId)
        );
        return response;
    }

    @Transactional
    public UserProfileResponse deactivateProfile(UUID targetUserId) {
        UserProfileEntity profile = findByAuthUserIdForUpdateOrThrow(targetUserId);
        if (profile.getProfileStatus() == ProfileStatus.DEACTIVATED) {
            throw new ConflictException(ErrorCode.INVALID_PROFILE_STATE, "User profile is already deactivated");
        }
        Instant now = clock.instant();
        profile.setProfileStatus(ProfileStatus.DEACTIVATED);
        profile.setUpdatedAt(now);
        UserProfileEntity saved = profileRepository.saveAndFlush(profile);
        evictProfileCache(targetUserId);
        outboxService.enqueue(
                "UserProfile",
                targetUserId,
                MessagingConstants.EVENT_USER_PROFILE_DEACTIVATED,
                MessagingConstants.ROUTING_USER_PROFILE_DEACTIVATED,
                Map.of("userId", targetUserId, "reason", "DEACTIVATED_BY_ADMIN")
        );
        return toResponse(saved);
    }

    @Transactional
    public void recalculateCompletion(UserProfileEntity profile, String primaryPhone, String city, Instant now) {
        ProfileCompletionEvaluator.CompletionResult result = ProfileCompletionEvaluator.evaluate(
                profile.getFirstName(),
                profile.getLastName(),
                profile.getDisplayName(),
                profile.getDateOfBirth(),
                profile.getBio(),
                profile.getAvatarUrl(),
                primaryPhone,
                city
        );
        profile.setProfileCompleted(result.completed());
        profile.setCompletionPercentage(result.percentage());
        profile.setUpdatedAt(now);
        UserProfileEntity saved = profileRepository.saveAndFlush(profile);
        cacheProfile(toResponse(saved));
    }

    public void createDefaultContactAndPreferences(UUID profileId, Instant now) {
        UserContactEntity contact = new UserContactEntity();
        contact.setUserProfileId(profileId);
        contact.setPreferredContactChannel(ContactChannel.EMAIL);
        contact.setCreatedAt(now);
        contact.setUpdatedAt(now);
        contactRepository.save(contact);

        UserPreferenceEntity preference = new UserPreferenceEntity();
        preference.setUserProfileId(profileId);
        preference.setPreferredLanguage("en");
        preference.setTimezone("UTC");
        preference.setCurrencyCode("USD");
        preference.setEmailNotificationsEnabled(true);
        preference.setSmsNotificationsEnabled(false);
        preference.setPushNotificationsEnabled(true);
        preference.setMarketingOptIn(false);
        preference.setDigestFrequency(DigestFrequency.IMMEDIATE);
        preference.setShowEmailPublicly(false);
        preference.setShowPhonePublicly(false);
        preference.setCreatedAt(now);
        preference.setUpdatedAt(now);
        preferenceRepository.save(preference);
    }

    public void evictProfileCache(UUID authUserId) {
        cacheService.evict(CacheConstants.PROFILE_PREFIX + authUserId);
    }

    public UserProfileEntity findForMutationOrThrow(UUID authUserId) {
        UserProfileEntity profile = findByAuthUserIdOrThrow(authUserId);
        enforceAccountEligible(profile.getAccountStatus());
        if (profile.getProfileStatus() == ProfileStatus.DEACTIVATED) {
            throw new ForbiddenOperationException(ErrorCode.PROFILE_DEACTIVATED, "User profile is deactivated");
        }
        return profile;
    }

    public void enforceAccountEligible(AccountLifecycleState state) {
        if (state == AccountLifecycleState.SUSPENDED) {
            throw new ForbiddenOperationException(ErrorCode.ACCOUNT_SUSPENDED, "Account has been suspended");
        }
        if (state == AccountLifecycleState.DEACTIVATED || state == AccountLifecycleState.DELETED) {
            throw new ForbiddenOperationException(ErrorCode.ACCOUNT_DEACTIVATED, "Account has been deactivated");
        }
    }

    private UserProfileResponse saveUpdatedProfileAndPublish(UserProfileEntity profile) {
        UserContactEntity contact = contactRepository.findById(profile.getId()).orElse(null);
        ProfileCompletionEvaluator.CompletionResult completion = ProfileCompletionEvaluator.evaluate(
                profile.getFirstName(),
                profile.getLastName(),
                profile.getDisplayName(),
                profile.getDateOfBirth(),
                profile.getBio(),
                profile.getAvatarUrl(),
                contact != null ? contact.getPrimaryPhone() : null,
                contact != null ? contact.getCity() : null
        );
        Instant now = clock.instant();
        profile.setProfileCompleted(completion.completed());
        profile.setCompletionPercentage(completion.percentage());
        profile.setUpdatedAt(now);

        UserProfileEntity saved = profileRepository.saveAndFlush(profile);
        UserProfileResponse response = toResponse(saved);
        cacheProfile(response);
        outboxService.enqueue(
                "UserProfile",
                saved.getAuthUserId(),
                MessagingConstants.EVENT_USER_PROFILE_UPDATED,
                MessagingConstants.ROUTING_USER_PROFILE_UPDATED,
                Map.of(
                        "userId", saved.getAuthUserId(),
                        "displayName", saved.getDisplayName() != null ? saved.getDisplayName() : "",
                        "profileCompleted", saved.isProfileCompleted()
                )
        );
        return response;
    }

    private UserProfileResponse getCachedOrLoadProfile(UUID authUserId) {
        return cacheService.getOrLoad(
                CacheConstants.PROFILE_PREFIX + authUserId,
                UserProfileResponse.class,
                userProperties.getCache().getProfileTtl(),
                userProperties.getCache().getJitterSeconds(),
                () -> toResponse(findByAuthUserIdOrThrow(authUserId))
        );
    }

    private void cacheProfile(UserProfileResponse response) {
        cacheService.put(
                CacheConstants.PROFILE_PREFIX + response.userId(),
                response,
                userProperties.getCache().getProfileTtl(),
                userProperties.getCache().getJitterSeconds()
        );
    }

    private UserProfileEntity findByAuthUserIdOrThrow(UUID authUserId) {
        return profileRepository.findByAuthUserId(authUserId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.USER_NOT_FOUND, "User profile not found"));
    }

    private UserProfileEntity findByAuthUserIdForUpdateOrThrow(UUID authUserId) {
        return profileRepository.findByAuthUserIdForUpdate(authUserId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.USER_NOT_FOUND, "User profile not found"));
    }

    private void checkExpectedVersion(Long expectedVersion, long actualVersion) {
        if (expectedVersion != null && expectedVersion.longValue() != actualVersion) {
            throw new ConflictException(
                    ErrorCode.DATA_CONFLICT,
                    "Profile was modified concurrently; reload the latest version and retry"
            );
        }
    }

    private AccountLifecycleState parseAccountState(String raw, AccountLifecycleState fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            return AccountLifecycleState.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return fallback;
        }
    }

    private String normalizeEmail(String email) {
        return email == null ? null : email.trim().toLowerCase(Locale.ROOT);
    }

    private String trimToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    public UserProfileResponse toResponse(UserProfileEntity entity) {
        return new UserProfileResponse(
                entity.getAuthUserId(),
                entity.getPrimaryEmail(),
                entity.getFirstName(),
                entity.getLastName(),
                entity.getDisplayName(),
                entity.getDateOfBirth(),
                entity.getAvatarUrl(),
                entity.getBio(),
                entity.getAccountStatus(),
                entity.isEmailVerified(),
                entity.getProfileStatus(),
                entity.isProfileCompleted(),
                entity.getCompletionPercentage(),
                entity.getVisibility(),
                entity.getVersion(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }
}
