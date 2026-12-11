package com.notification.main.features.template.api.dto.response;

import com.notification.main.features.template.infrastructure.persistence.entity.NotificationTemplateVersionEntity;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

public record TemplateVersionResponse(
        UUID versionId,
        UUID templateId,
        int versionNumber,
        String subjectTemplate,
        String bodyTemplate,
        Set<String> requiredVariables,
        boolean active,
        UUID createdBy,
        Instant createdAt
) {
    public static TemplateVersionResponse from(NotificationTemplateVersionEntity entity) {
        return new TemplateVersionResponse(
                entity.getId(),
                entity.getTemplateId(),
                entity.getVersionNumber(),
                entity.getSubjectTemplate(),
                entity.getBodyTemplate(),
                TemplateResponse.parseVariables(entity.getRequiredVariables()),
                entity.isActive(),
                entity.getCreatedBy(),
                entity.getCreatedAt()
        );
    }
}
