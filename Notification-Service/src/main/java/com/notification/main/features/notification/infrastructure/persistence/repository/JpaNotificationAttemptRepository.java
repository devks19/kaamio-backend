package com.notification.main.features.notification.infrastructure.persistence.repository;

import com.notification.main.features.notification.infrastructure.persistence.entity.NotificationAttemptEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface JpaNotificationAttemptRepository extends JpaRepository<NotificationAttemptEntity, UUID> {

    List<NotificationAttemptEntity> findByNotificationIdOrderByAttemptNumberDesc(UUID notificationId);
}
