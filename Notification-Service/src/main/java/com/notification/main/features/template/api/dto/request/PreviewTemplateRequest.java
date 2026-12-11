package com.notification.main.features.template.api.dto.request;

import java.util.Map;

public record PreviewTemplateRequest(
        Integer versionNumber,
        Map<String, Object> variables,
        Boolean htmlEscape
) {
}
