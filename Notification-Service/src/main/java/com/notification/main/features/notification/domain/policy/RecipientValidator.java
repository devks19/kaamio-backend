package com.notification.main.features.notification.domain.policy;

import com.notification.main.features.notification.domain.enums.NotificationChannel;
import com.notification.main.shared.exception.ErrorCode;
import com.notification.main.shared.exception.ValidationException;

import java.util.Locale;
import java.util.regex.Pattern;

public final class RecipientValidator {

    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,63}$");
    private static final Pattern E164_PHONE_PATTERN =
            Pattern.compile("^\\+[1-9]\\d{7,14}$");

    private RecipientValidator() {
    }

    public static String validateAndNormalize(NotificationChannel channel, String destination) {
        if (channel == null) {
            throw new ValidationException(ErrorCode.UNSUPPORTED_CHANNEL, "Notification channel is required");
        }
        if (destination == null || destination.isBlank()) {
            throw new ValidationException(ErrorCode.INVALID_RECIPIENT, "Recipient destination is required");
        }
        String trimmed = destination.trim();
        return switch (channel) {
            case EMAIL -> {
                if (trimmed.length() > 254 || !EMAIL_PATTERN.matcher(trimmed).matches()) {
                    throw new ValidationException(ErrorCode.INVALID_RECIPIENT, "Invalid email recipient address");
                }
                yield trimmed.toLowerCase(Locale.ROOT);
            }
            case SMS -> {
                if (!E164_PHONE_PATTERN.matcher(trimmed).matches()) {
                    throw new ValidationException(ErrorCode.INVALID_RECIPIENT, "Invalid E.164 SMS recipient number");
                }
                yield trimmed;
            }
        };
    }

    public static boolean isValid(NotificationChannel channel, String destination) {
        try {
            validateAndNormalize(channel, destination);
            return true;
        } catch (ValidationException ex) {
            return false;
        }
    }
}
