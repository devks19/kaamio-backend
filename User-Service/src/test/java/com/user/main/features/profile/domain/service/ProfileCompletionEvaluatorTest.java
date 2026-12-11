package com.user.main.features.profile.domain.service;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProfileCompletionEvaluatorTest {

    @Test
    void calculatesPartialAndFullCompletionAccurately() {
        ProfileCompletionEvaluator.CompletionResult partial = ProfileCompletionEvaluator.evaluate(
                "Alice", null, "Alice", null, null, null, null, null
        );
        assertFalse(partial.completed());
        assertEquals(40, partial.percentage());

        ProfileCompletionEvaluator.CompletionResult completeCore = ProfileCompletionEvaluator.evaluate(
                "Alice", "Smith", "Alice Smith", null, null, null, null, null
        );
        assertTrue(completeCore.completed());
        assertEquals(60, completeCore.percentage());

        ProfileCompletionEvaluator.CompletionResult full = ProfileCompletionEvaluator.evaluate(
                "Alice", "Smith", "Alice Smith",
                LocalDate.of(1995, 5, 10),
                "Platform user",
                "https://cdn.kaamio.test/avatar.png",
                "+15551234567",
                "Austin"
        );
        assertTrue(full.completed());
        assertEquals(100, full.percentage());
    }
}
