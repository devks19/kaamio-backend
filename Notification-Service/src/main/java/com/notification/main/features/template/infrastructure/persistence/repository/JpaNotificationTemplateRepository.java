package com.notification.main.features.template.infrastructure.persistence.repository;

import com.notification.main.features.notification.domain.enums.NotificationCategory;
import com.notification.main.features.notification.domain.enums.NotificationChannel;
import com.notification.main.features.template.infrastructure.persistence.entity.NotificationTemplateEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface JpaNotificationTemplateRepository extends JpaRepository<NotificationTemplateEntity, UUID> {

    Optional<NotificationTemplateEntity> findByCodeIgnoreCase(String code);

    boolean existsByCodeIgnoreCase(String code);

    @Query("""
            SELECT t FROM NotificationTemplateEntity t
            WHERE (:activeOnly = false OR t.active = true)
              AND (:hasChannel = false OR t.channel = :channel)
              AND (:hasCategory = false OR t.category = :category)
              AND (:hasSearch = false
                   OR LOWER(t.code) LIKE :searchPattern
                   OR LOWER(t.name) LIKE :searchPattern)
            """)
    Page<NotificationTemplateEntity> searchTemplates(
            @Param("activeOnly") boolean activeOnly,
            @Param("hasChannel") boolean hasChannel,
            @Param("channel") NotificationChannel channel,
            @Param("hasCategory") boolean hasCategory,
            @Param("category") NotificationCategory category,
            @Param("hasSearch") boolean hasSearch,
            @Param("searchPattern") String searchPattern,
            Pageable pageable
    );
}
