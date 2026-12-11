package com.notification.main.features.preference.infrastructure.persistence.repository;

import com.notification.main.features.notification.domain.enums.NotificationCategory;
import com.notification.main.features.notification.domain.enums.NotificationChannel;
import com.notification.main.features.preference.infrastructure.persistence.entity.NotificationPreferenceEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface JpaNotificationPreferenceRepository extends JpaRepository<NotificationPreferenceEntity, UUID> {

    List<NotificationPreferenceEntity> findByOwnerUserIdOrderByChannelAscCategoryAsc(UUID ownerUserId);

    Optional<NotificationPreferenceEntity> findByOwnerUserIdAndChannelAndCategory(
            UUID ownerUserId,
            NotificationChannel channel,
            NotificationCategory category
    );
}
