package com.auth.main.features.authentication.domain.service;

import com.auth.main.shared.exception.ValidationException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PasswordPolicyValidatorTest {

    @Test
    void acceptsStrongPassword() {
        assertDoesNotThrow(() -> PasswordPolicyValidator.validate("Str0ng!Pass2026"));
    }

    @Test
    void rejectsShortOrNullPassword() {
        assertThrows(ValidationException.class, () -> PasswordPolicyValidator.validate(null));
        assertThrows(ValidationException.class, () -> PasswordPolicyValidator.validate("Aa1!abc"));
    }

    @Test
    void rejectsMissingComplexityClasses() {
        assertThrows(ValidationException.class, () -> PasswordPolicyValidator.validate("alllowercase1!"));
        assertThrows(ValidationException.class, () -> PasswordPolicyValidator.validate("ALLUPPERCASE1!"));
        assertThrows(ValidationException.class, () -> PasswordPolicyValidator.validate("NoDigitsHere!"));
        assertThrows(ValidationException.class, () -> PasswordPolicyValidator.validate("NoSpecialChar1"));
    }
}
