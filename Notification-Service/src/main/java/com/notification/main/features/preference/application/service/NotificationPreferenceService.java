package com.notification.main.features.preference.application.service;

import com.notification.main.features.notification.domain.enums.NotificationCategory;
import com.notification.main.features.notification.domain.enums.NotificationChannel;
import com.notification.main.features.preference.api.dto.request.UpdatePreferenceItemRequest;
import com.notification.main.features.preference.api.dto.request.UpdatePreferencesRequest;
import com.notification.main.features.preference.api.dto.response.NotificationPreferenceResponse;
import com.notification.main.features.preference.domain.policy.PreferenceEvaluationPolicy;
import com.notification.main.features.preference.infrastructure.persistence.entity.NotificationPreferenceEntity;
import com.notification.main.features.preference.infrastructure.persistence.repository.JpaNotificationPreferenceRepository;
import com.notification.main.infrastructure.cache.TwoLevelCacheService;
import com.notification.main.infrastructure.config.NotificationProperties;
import com.notification.main.shared.constants.CacheConstants;
import com.notification.main.shared.exception.ValidationException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class NotificationPreferenceService {

    private final JpaNotificationPreferenceRepository preferenceRepository;
    private final TwoLevelCacheService cacheService;
    private final NotificationProperties properties;

    @Transactional(readOnly = true)
    public NotificationPreferenceResponse.UserPreferenceMatrixResponse getPreferences(UUID ownerUserId) {
        return cacheService.getOrLoad(
                CacheConstants.PREFERENCE_PREFIX + ownerUserId,
                NotificationPreferenceResponse.UserPreferenceMatrixResponse.class,
                properties.getCache().getPreferenceTtl(),
                properties.getCache().getJitterSeconds(),
                () -> buildEffectiveMatrix(ownerUserId)
        );
    }

    @Transactional(readOnly = true)
    public PreferenceEvaluationPolicy.PreferenceDecision evaluateDeliveryPermission(
            UUID ownerUserId,
            NotificationChannel channel,
            NotificationCategory category,
            boolean explicitMandatory
    ) {
        if (PreferenceEvaluationPolicy.isMandatoryCategory(category, explicitMandatory)) {
            return new PreferenceEvaluationPolicy.PreferenceDecision(true, "Mandatory security or transactional notice");
        }
        if (ownerUserId == null) {
            return PreferenceEvaluationPolicy.evaluate(category, explicitMandatory, null, null);
        }

        NotificationPreferenceResponse.UserPreferenceMatrixResponse matrix = getPreferences(ownerUserId);
        for (NotificationPreferenceResponse item : matrix.preferences()) {
            if (item.channel() == channel && item.category() == category) {
                return PreferenceEvaluationPolicy.evaluate(
                        category,
                        explicitMandatory,
                        item.enabled(),
                        item.optedOut()
                );
            }
        }
        return PreferenceEvaluationPolicy.evaluate(category, explicitMandatory, null, null);
    }

    @Transactional
    public NotificationPreferenceResponse.UserPreferenceMatrixResponse updatePreferences(
            UUID ownerUserId,
            UpdatePreferencesRequest request
    ) {
        for (UpdatePreferenceItemRequest item : request.preferences()) {
            if (item.category() == NotificationCategory.SECURITY
                    && (!Boolean.TRUE.equals(item.enabled()) || Boolean.TRUE.equals(item.optedOut()))) {
                throw new ValidationException("Security notifications are mandatory and cannot be disabled");
            }
        }

        for (UpdatePreferenceItemRequest item : request.preferences()) {
            NotificationPreferenceEntity entity = preferenceRepository
                    .findByOwnerUserIdAndChannelAndCategory(ownerUserId, item.channel(), item.category())
                    .orElseGet(() -> {
                        NotificationPreferenceEntity fresh = new NotificationPreferenceEntity();
                        fresh.setId(UUID.randomUUID());
                        fresh.setOwnerUserId(ownerUserId);
                        fresh.setChannel(item.channel());
                        fresh.setCategory(item.category());
                        return fresh;
                    });
            boolean optedOut = Boolean.TRUE.equals(item.optedOut());
            entity.setEnabled(Boolean.TRUE.equals(item.enabled()) && !optedOut);
            entity.setOptedOut(optedOut);
            entity.setConsentSource(item.consentSource() != null && !item.consentSource().isBlank()
                    ? item.consentSource().trim() : "USER_API");
            preferenceRepository.saveAndFlush(entity);
        }

        cacheService.evict(CacheConstants.PREFERENCE_PREFIX + ownerUserId);
        return buildEffectiveMatrix(ownerUserId);
    }

    @Transactional
    public void suppressOptionalPreferencesOnDeactivation(UUID ownerUserId, String reason) {
        if (ownerUserId == null) {
            return;
        }
        for (NotificationChannel channel : NotificationChannel.values()) {
            for (NotificationCategory category : NotificationCategory.values()) {
                if (category == NotificationCategory.SECURITY) {
                    continue;
                }
                NotificationPreferenceEntity entity = preferenceRepository
                        .findByOwnerUserIdAndChannelAndCategory(ownerUserId, channel, category)
                        .orElseGet(() -> {
                            NotificationPreferenceEntity fresh = new NotificationPreferenceEntity();
                            fresh.setId(UUID.randomUUID());
                            fresh.setOwnerUserId(ownerUserId);
                            fresh.setChannel(channel);
                            fresh.setCategory(category);
                            return fresh;
                        });
                entity.setEnabled(false);
                entity.setOptedOut(true);
                entity.setConsentSource(reason != null ? reason : "ACCOUNT_DEACTIVATED");
                preferenceRepository.save(entity);
            }
        }
        preferenceRepository.flush();
        cacheService.evict(CacheConstants.PREFERENCE_PREFIX + ownerUserId);
    }

    private NotificationPreferenceResponse.UserPreferenceMatrixResponse buildEffectiveMatrix(UUID ownerUserId) {
        Map<String, NotificationPreferenceEntity> existingMap = new HashMap<>();
        preferenceRepository.findByOwnerUserIdOrderByChannelAscCategoryAsc(ownerUserId)
                .forEach(p -> existingMap.put(p.getChannel() + ":" + p.getCategory(), p));

        List<NotificationPreferenceResponse> merged = new ArrayList<>();
        for (NotificationChannel channel : NotificationChannel.values()) {
            for (NotificationCategory category : NotificationCategory.values()) {
                NotificationPreferenceEntity saved = existingMap.get(channel + ":" + category);
                boolean mandatory = PreferenceEvaluationPolicy.isMandatoryCategory(category, false);
                if (saved != null) {
                    PreferenceEvaluationPolicy.PreferenceDecision decision =
                            PreferenceEvaluationPolicy.evaluate(category, false, saved.isEnabled(), saved.isOptedOut());
                    merged.add(new NotificationPreferenceResponse(
                            channel,
                            category,
                            decision.allowed(),
                            !mandatory && saved.isOptedOut(),
                            mandatory,
                            false,
                            saved.getConsentSource(),
                            saved.getUpdatedAt()
                    ));
                } else {
                    PreferenceEvaluationPolicy.PreferenceDecision defDecision =
                            PreferenceEvaluationPolicy.evaluate(category, false, null, null);
                    merged.add(new NotificationPreferenceResponse(
                            channel,
                            category,
                            defDecision.allowed(),
                            !defDecision.allowed(),
                            mandatory,
                            true,
                            "DEFAULT_POLICY",
                            null
                    ));
                }
            }
        }
        return new NotificationPreferenceResponse.UserPreferenceMatrixResponse(ownerUserId, List.copyOf(merged));
    }
}
