package com.notification.main.features.template.api.dto.response;

import com.notification.main.features.notification.domain.enums.NotificationChannel;

public record TemplatePreviewResponse(
        String templateCode,
        int versionNumber,
        NotificationChannel channel,
        String renderedSubject,
        String renderedBody
) {
}
