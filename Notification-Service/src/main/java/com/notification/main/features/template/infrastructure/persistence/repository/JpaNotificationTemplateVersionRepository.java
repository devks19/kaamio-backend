package com.notification.main.features.template.infrastructure.persistence.repository;

import com.notification.main.features.template.infrastructure.persistence.entity.NotificationTemplateVersionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface JpaNotificationTemplateVersionRepository extends JpaRepository<NotificationTemplateVersionEntity, UUID> {

    Optional<NotificationTemplateVersionEntity> findByTemplateIdAndVersionNumber(UUID templateId, int versionNumber);

    Optional<NotificationTemplateVersionEntity> findTopByTemplateIdOrderByVersionNumberDesc(UUID templateId);

    List<NotificationTemplateVersionEntity> findByTemplateIdOrderByVersionNumberDesc(UUID templateId);
}
