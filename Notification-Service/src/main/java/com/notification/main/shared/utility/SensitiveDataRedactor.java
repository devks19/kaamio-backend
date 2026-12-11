package com.notification.main.shared.utility;

import java.util.regex.Pattern;

/**
 * Masks recipient addresses and scrubs secret/token patterns from persisted errors and logs.
 */
public final class SensitiveDataRedactor {

    private static final Pattern BEARER_PATTERN = Pattern.compile("(?i)(bearer\\s+|api[_-]?key[=:\\s]+)[^\\s,;]+");

    private SensitiveDataRedactor() {
    }

    public static String maskAddress(String address) {
        if (address == null || address.isBlank()) {
            return "***";
        }
        String trimmed = address.trim();
        int atIdx = trimmed.indexOf('@');
        if (atIdx > 0) {
            String local = trimmed.substring(0, atIdx);
            String domain = trimmed.substring(atIdx + 1);
            String maskedLocal = local.length() <= 2 ? local.charAt(0) + "***" : local.substring(0, 2) + "***";
            return maskedLocal + "@" + domain;
        }
        if (trimmed.length() <= 4) {
            return "***";
        }
        return "***" + trimmed.substring(trimmed.length() - 4);
    }

    public static String sanitizeErrorMessage(String raw, int maxLen) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String clean = BEARER_PATTERN.matcher(raw).replaceAll("$1[REDACTED]");
        clean = clean.replaceAll("[\\r\\n]+", " ").trim();
        return clean.length() <= maxLen ? clean : clean.substring(0, maxLen);
    }
}
