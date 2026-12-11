package com.notification.main.features.preference.domain.policy;

import com.notification.main.features.notification.domain.enums.NotificationCategory;

/**
 * Explicit opt-in / opt-out evaluation policy respecting mandatory transactional/security notices.
 */
public final class PreferenceEvaluationPolicy {

    private PreferenceEvaluationPolicy() {
    }

    public static boolean isMandatoryCategory(NotificationCategory category, boolean explicitMandatoryFlag) {
        return explicitMandatoryFlag || category == NotificationCategory.SECURITY;
    }

    public static PreferenceDecision evaluate(
            NotificationCategory category,
            boolean explicitMandatoryFlag,
            Boolean explicitEnabled,
            Boolean explicitOptedOut
    ) {
        if (isMandatoryCategory(category, explicitMandatoryFlag)) {
            return new PreferenceDecision(true, "Mandatory security or transactional notice");
        }
        if (explicitEnabled != null || explicitOptedOut != null) {
            boolean optedOut = Boolean.TRUE.equals(explicitOptedOut);
            boolean enabled = explicitEnabled == null || explicitEnabled;
            if (optedOut || !enabled) {
                return new PreferenceDecision(false, "Suppressed by user notification preference");
            }
            return new PreferenceDecision(true, "Permitted by user preference");
        }
        // Explicit default policy when no record exists: marketing requires opt-in; operational categories default enabled
        if (category == NotificationCategory.MARKETING) {
            return new PreferenceDecision(false, "Marketing notifications require explicit opt-in");
        }
        return new PreferenceDecision(true, "Permitted by default transactional policy");
    }

    public record PreferenceDecision(boolean allowed, String reason) {
    }
}
