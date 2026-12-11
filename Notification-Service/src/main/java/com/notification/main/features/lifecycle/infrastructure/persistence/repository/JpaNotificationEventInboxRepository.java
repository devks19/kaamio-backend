package com.notification.main.features.lifecycle.infrastructure.persistence.repository;

import com.notification.main.features.lifecycle.infrastructure.persistence.entity.NotificationEventInboxEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface JpaNotificationEventInboxRepository extends JpaRepository<NotificationEventInboxEntity, UUID> {

    boolean existsByEventId(String eventId);
}
