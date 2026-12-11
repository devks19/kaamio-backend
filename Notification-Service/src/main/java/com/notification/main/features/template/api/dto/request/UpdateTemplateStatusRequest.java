package com.notification.main.features.template.api.dto.request;

import jakarta.validation.constraints.NotNull;

public record UpdateTemplateStatusRequest(
        @NotNull(message = "active flag is required")
        Boolean active,

        Integer activateVersionNumber,

        Long version
) {
}
