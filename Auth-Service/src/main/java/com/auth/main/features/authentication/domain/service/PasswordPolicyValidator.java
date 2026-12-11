package com.auth.main.features.authentication.domain.service;

import com.auth.main.shared.exception.ValidationException;

import java.util.regex.Pattern;

/**
 * Pure domain password complexity policy (no framework dependencies).
 */
public final class PasswordPolicyValidator {

    private static final int MIN_LENGTH = 8;
    private static final int MAX_LENGTH = 128;
    private static final Pattern UPPER = Pattern.compile("[A-Z]");
    private static final Pattern LOWER = Pattern.compile("[a-z]");
    private static final Pattern DIGIT = Pattern.compile("[0-9]");
    private static final Pattern SPECIAL = Pattern.compile("[^A-Za-z0-9\\s]");

    private PasswordPolicyValidator() {
    }

    public static void validate(String rawPassword) {
        if (rawPassword == null || rawPassword.length() < MIN_LENGTH || rawPassword.length() > MAX_LENGTH) {
            throw new ValidationException("Password must be between 8 and 128 characters");
        }
        if (!UPPER.matcher(rawPassword).find()
                || !LOWER.matcher(rawPassword).find()
                || !DIGIT.matcher(rawPassword).find()
                || !SPECIAL.matcher(rawPassword).find()) {
            throw new ValidationException(
                    "Password must contain at least one uppercase letter, lowercase letter, digit, and special character"
            );
        }
    }
}
