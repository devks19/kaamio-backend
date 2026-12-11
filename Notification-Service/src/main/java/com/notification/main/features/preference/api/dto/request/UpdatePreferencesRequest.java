package com.notification.main.features.preference.api.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;

import java.util.List;

public record UpdatePreferencesRequest(
        @NotEmpty(message = "At least one preference item is required")
        @Valid
        List<UpdatePreferenceItemRequest> preferences
) {
}
