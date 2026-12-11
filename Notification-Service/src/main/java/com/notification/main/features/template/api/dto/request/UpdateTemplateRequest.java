package com.notification.main.features.template.api.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.Set;

public record UpdateTemplateRequest(
        @NotBlank(message = "Template name is required")
        @Size(max = 160)
        String name,

        @Size(max = 500)
        String description,

        @Size(max = 255)
        String subjectTemplate,

        @NotBlank(message = "bodyTemplate is required")
        String bodyTemplate,

        Set<String> requiredVariables,

        Boolean activateNewVersion,

        Long version
) {
}
