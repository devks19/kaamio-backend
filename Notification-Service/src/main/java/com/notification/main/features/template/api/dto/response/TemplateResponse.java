package com.notification.main.features.template.api.dto.response;

import com.notification.main.features.notification.domain.enums.NotificationCategory;
import com.notification.main.features.notification.domain.enums.NotificationChannel;
import com.notification.main.features.template.infrastructure.persistence.entity.NotificationTemplateEntity;
import com.notification.main.features.template.infrastructure.persistence.entity.NotificationTemplateVersionEntity;

import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

public record TemplateResponse(
        UUID templateId,
        String code,
        String name,
        NotificationChannel channel,
        NotificationCategory category,
        String description,
        int activeVersion,
        boolean active,
        long version,
        String subjectTemplate,
        String bodyTemplate,
        Set<String> requiredVariables,
        Instant createdAt,
        Instant updatedAt
) {
    public static TemplateResponse from(
            NotificationTemplateEntity template,
            NotificationTemplateVersionEntity versionEntity
    ) {
        Set<String> reqVars = parseVariables(versionEntity != null ? versionEntity.getRequiredVariables() : null);
        return new TemplateResponse(
                template.getId(),
                template.getCode(),
                template.getName(),
                template.getChannel(),
                template.getCategory(),
                template.getDescription(),
                template.getActiveVersion(),
                template.isActive(),
                template.getVersion(),
                versionEntity != null ? versionEntity.getSubjectTemplate() : null,
                versionEntity != null ? versionEntity.getBodyTemplate() : null,
                reqVars,
                template.getCreatedAt(),
                template.getUpdatedAt()
        );
    }

    public static Set<String> parseVariables(String csv) {
        if (csv == null || csv.isBlank()) {
            return Set.of();
        }
        Set<String> vars = new LinkedHashSet<>();
        Arrays.stream(csv.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .forEach(vars::add);
        return Set.copyOf(vars);
    }
}
