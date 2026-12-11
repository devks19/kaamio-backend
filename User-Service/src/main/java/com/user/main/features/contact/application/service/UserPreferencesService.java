package com.user.main.features.contact.application.service;

import com.user.main.features.contact.api.dto.request.PatchUserPreferencesRequest;
import com.user.main.features.contact.api.dto.request.UpdateUserPreferencesRequest;
import com.user.main.features.contact.api.dto.response.UserPreferencesResponse;
import com.user.main.features.contact.infrastructure.persistence.entity.UserPreferenceEntity;
import com.user.main.features.contact.infrastructure.persistence.repository.JpaUserPreferenceRepository;
import com.user.main.features.profile.application.service.UserProfileService;
import com.user.main.features.profile.infrastructure.persistence.entity.UserProfileEntity;
import com.user.main.infrastructure.cache.TwoLevelCacheService;
import com.user.main.infrastructure.config.UserProperties;
import com.user.main.infrastructure.security.AuthenticatedUser;
import com.user.main.shared.constants.CacheConstants;
import com.user.main.shared.exception.ConflictException;
import com.user.main.shared.exception.ErrorCode;
import com.user.main.shared.exception.ResourceNotFoundException;
import com.user.main.shared.exception.ValidationException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.Locale;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class UserPreferencesService {

    private final JpaUserPreferenceRepository preferenceRepository;
    private final UserProfileService profileService;
    private final TwoLevelCacheService cacheService;
    private final UserProperties userProperties;
    private final Clock clock;

    @Transactional(readOnly = true)
    public UserPreferencesResponse getMyPreferences(AuthenticatedUser currentUser) {
        return cacheService.getOrLoad(
                cacheKey(currentUser.userId()),
                UserPreferencesResponse.class,
                userProperties.getCache().getPreferencesTtl(),
                userProperties.getCache().getJitterSeconds(),
                () -> {
                    UserProfileEntity profile = profileService.findForMutationOrThrow(currentUser.userId());
                    UserPreferenceEntity entity = findPreferenceOrThrow(profile.getId());
                    return toResponse(currentUser.userId(), entity);
                }
        );
    }

    @Transactional
    public UserPreferencesResponse updateMyPreferences(
            AuthenticatedUser currentUser,
            UpdateUserPreferencesRequest request
    ) {
        UserProfileEntity profile = profileService.findForMutationOrThrow(currentUser.userId());
        UserPreferenceEntity entity = findPreferenceOrThrow(profile.getId());
        checkExpectedVersion(request.expectedVersion(), entity.getVersion());

        entity.setPreferredLanguage(request.preferredLanguage().trim());
        entity.setTimezone(validateTimezone(request.timezone()));
        entity.setCurrencyCode(request.currencyCode().trim().toUpperCase(Locale.ROOT));
        entity.setEmailNotificationsEnabled(request.emailNotificationsEnabled());
        entity.setSmsNotificationsEnabled(request.smsNotificationsEnabled());
        entity.setPushNotificationsEnabled(request.pushNotificationsEnabled());
        entity.setMarketingOptIn(request.marketingOptIn());
        entity.setDigestFrequency(request.digestFrequency());
        entity.setShowEmailPublicly(request.showEmailPublicly());
        entity.setShowPhonePublicly(request.showPhonePublicly());
        entity.setUpdatedAt(clock.instant());

        UserPreferenceEntity saved = preferenceRepository.saveAndFlush(entity);
        UserPreferencesResponse response = toResponse(currentUser.userId(), saved);
        cachePreferences(currentUser.userId(), response);
        return response;
    }

    @Transactional
    public UserPreferencesResponse patchMyPreferences(
            AuthenticatedUser currentUser,
            PatchUserPreferencesRequest request
    ) {
        UserProfileEntity profile = profileService.findForMutationOrThrow(currentUser.userId());
        UserPreferenceEntity entity = findPreferenceOrThrow(profile.getId());
        checkExpectedVersion(request.expectedVersion(), entity.getVersion());

        if (request.preferredLanguage() != null) {
            entity.setPreferredLanguage(request.preferredLanguage().trim());
        }
        if (request.timezone() != null) {
            entity.setTimezone(validateTimezone(request.timezone()));
        }
        if (request.currencyCode() != null) {
            entity.setCurrencyCode(request.currencyCode().trim().toUpperCase(Locale.ROOT));
        }
        if (request.emailNotificationsEnabled() != null) {
            entity.setEmailNotificationsEnabled(request.emailNotificationsEnabled());
        }
        if (request.smsNotificationsEnabled() != null) {
            entity.setSmsNotificationsEnabled(request.smsNotificationsEnabled());
        }
        if (request.pushNotificationsEnabled() != null) {
            entity.setPushNotificationsEnabled(request.pushNotificationsEnabled());
        }
        if (request.marketingOptIn() != null) {
            entity.setMarketingOptIn(request.marketingOptIn());
        }
        if (request.digestFrequency() != null) {
            entity.setDigestFrequency(request.digestFrequency());
        }
        if (request.showEmailPublicly() != null) {
            entity.setShowEmailPublicly(request.showEmailPublicly());
        }
        if (request.showPhonePublicly() != null) {
            entity.setShowPhonePublicly(request.showPhonePublicly());
        }
        entity.setUpdatedAt(clock.instant());

        UserPreferenceEntity saved = preferenceRepository.saveAndFlush(entity);
        UserPreferencesResponse response = toResponse(currentUser.userId(), saved);
        cachePreferences(currentUser.userId(), response);
        return response;
    }

    public void evictPreferencesCache(UUID authUserId) {
        cacheService.evict(cacheKey(authUserId));
    }

    private UserPreferenceEntity findPreferenceOrThrow(UUID profileId) {
        return preferenceRepository.findById(profileId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.USER_NOT_FOUND, "User preferences record not found"));
    }

    private String validateTimezone(String rawTimezone) {
        try {
            ZoneId zoneId = ZoneId.of(rawTimezone.trim());
            return zoneId.getId();
        } catch (DateTimeException ex) {
            throw new ValidationException("Invalid IANA timezone: " + rawTimezone);
        }
    }

    private void checkExpectedVersion(Long expectedVersion, long actualVersion) {
        if (expectedVersion != null && expectedVersion.longValue() != actualVersion) {
            throw new ConflictException(
                    ErrorCode.DATA_CONFLICT,
                    "Preferences were modified concurrently; reload and retry"
            );
        }
    }

    private void cachePreferences(UUID authUserId, UserPreferencesResponse response) {
        cacheService.put(
                cacheKey(authUserId),
                response,
                userProperties.getCache().getPreferencesTtl(),
                userProperties.getCache().getJitterSeconds()
        );
    }

    private String cacheKey(UUID authUserId) {
        return CacheConstants.PREFERENCES_PREFIX + authUserId;
    }

    private UserPreferencesResponse toResponse(UUID authUserId, UserPreferenceEntity entity) {
        return new UserPreferencesResponse(
                authUserId,
                entity.getPreferredLanguage(),
                entity.getTimezone(),
                entity.getCurrencyCode(),
                entity.isEmailNotificationsEnabled(),
                entity.isSmsNotificationsEnabled(),
                entity.isPushNotificationsEnabled(),
                entity.isMarketingOptIn(),
                entity.getDigestFrequency(),
                entity.isShowEmailPublicly(),
                entity.isShowPhonePublicly(),
                entity.getVersion(),
                entity.getUpdatedAt()
        );
    }
}
