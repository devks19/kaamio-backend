package com.notification.main.features.template.api.dto.request;

import com.notification.main.features.notification.domain.enums.NotificationCategory;
import com.notification.main.features.notification.domain.enums.NotificationChannel;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.Set;

public record CreateTemplateRequest(
        @NotBlank(message = "Template code is required")
        @Size(max = 64)
        @Pattern(regexp = "^[A-Za-z0-9_.-]+$", message = "Template code may only contain alphanumeric, '.', '_', '-'")
        String code,

        @NotBlank(message = "Template name is required")
        @Size(max = 160)
        String name,

        @NotNull(message = "Notification channel is required")
        NotificationChannel channel,

        @NotNull(message = "Notification category is required")
        NotificationCategory category,

        @Size(max = 500)
        String description,

        @Size(max = 255)
        String subjectTemplate,

        @NotBlank(message = "bodyTemplate is required")
        String bodyTemplate,

        Set<String> requiredVariables,

        Boolean active
) {
}
