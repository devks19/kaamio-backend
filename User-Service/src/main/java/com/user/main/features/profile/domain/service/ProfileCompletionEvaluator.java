package com.user.main.features.profile.domain.service;

import java.time.LocalDate;

/**
 * Pure domain policy calculating profile completion metrics deterministically.
 */
public final class ProfileCompletionEvaluator {

    private ProfileCompletionEvaluator() {
    }

    public static CompletionResult evaluate(
            String firstName,
            String lastName,
            String displayName,
            LocalDate dateOfBirth,
            String bio,
            String avatarUrl,
            String primaryPhone,
            String city
    ) {
        int score = 0;
        if (hasText(firstName)) score += 20;
        if (hasText(lastName)) score += 20;
        if (hasText(displayName)) score += 20;
        if (hasText(primaryPhone)) score += 15;
        if (hasText(city)) score += 10;
        if (hasText(bio)) score += 5;
        if (hasText(avatarUrl)) score += 5;
        if (dateOfBirth != null) score += 5;

        boolean completed = hasText(firstName) && hasText(lastName) && hasText(displayName);
        return new CompletionResult(completed, Math.min(100, score));
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    public record CompletionResult(boolean completed, int percentage) {
    }
}
