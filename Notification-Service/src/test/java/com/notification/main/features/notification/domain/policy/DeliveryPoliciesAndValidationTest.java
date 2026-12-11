package com.notification.main.features.notification.domain.policy;

import com.notification.main.features.notification.domain.enums.DeliveryStatus;
import com.notification.main.features.notification.domain.enums.FailureClassification;
import com.notification.main.features.notification.domain.enums.NotificationCategory;
import com.notification.main.features.notification.domain.enums.NotificationChannel;
import com.notification.main.features.preference.domain.policy.PreferenceEvaluationPolicy;
import com.notification.main.shared.exception.ConflictException;
import com.notification.main.shared.exception.ValidationException;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DeliveryPoliciesAndValidationTest {

    @Test
    void enforcesDeliveryStateMachineAndRetryPolicy() {
        DeliveryStateTransitionPolicy.validateTransition(DeliveryStatus.PENDING, DeliveryStatus.PROCESSING);
        DeliveryStateTransitionPolicy.validateTransition(DeliveryStatus.PROCESSING, DeliveryStatus.ACCEPTED);
        DeliveryStateTransitionPolicy.validateTransition(DeliveryStatus.ACCEPTED, DeliveryStatus.SENT);
        DeliveryStateTransitionPolicy.validateTransition(DeliveryStatus.SENT, DeliveryStatus.DELIVERED);

        assertThatThrownBy(() -> DeliveryStateTransitionPolicy.validateTransition(DeliveryStatus.DELIVERED, DeliveryStatus.FAILED))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> DeliveryStateTransitionPolicy.validateTransition(DeliveryStatus.CANCELLED, DeliveryStatus.PROCESSING))
                .isInstanceOf(ConflictException.class);

        assertThat(RetryPolicy.shouldRetry(FailureClassification.TRANSIENT, 1, 5)).isTrue();
        assertThat(RetryPolicy.shouldRetry(FailureClassification.RATE_LIMITED, 2, 5)).isTrue();
        assertThat(RetryPolicy.shouldRetry(FailureClassification.TIMEOUT, 5, 5)).isFalse();
        assertThat(RetryPolicy.shouldRetry(FailureClassification.PERMANENT_AUTH_ERROR, 1, 5)).isFalse();
        assertThat(RetryPolicy.shouldRetry(FailureClassification.PERMANENT_INVALID_RECIPIENT, 1, 5)).isFalse();

        Duration delay1 = RetryPolicy.computeBackoffDelay(1, 15, 1800, 2.0, 0.2);
        Duration delay4 = RetryPolicy.computeBackoffDelay(4, 15, 1800, 2.0, 0.2);
        assertThat(delay1.getSeconds()).isBetween(12L, 18L);
        assertThat(delay4.getSeconds()).isBetween(96L, 144L);
    }

    @Test
    void validatesRecipientsAndPreferenceDefaults() {
        assertThat(RecipientValidator.validateAndNormalize(NotificationChannel.EMAIL, " User@Example.COM "))
                .isEqualTo("user@example.com");
        assertThat(RecipientValidator.validateAndNormalize(NotificationChannel.SMS, "+919876543210"))
                .isEqualTo("+919876543210");

        assertThatThrownBy(() -> RecipientValidator.validateAndNormalize(NotificationChannel.EMAIL, "not-an-email"))
                .isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> RecipientValidator.validateAndNormalize(NotificationChannel.SMS, "0987654321"))
                .isInstanceOf(ValidationException.class);

        assertThat(PreferenceEvaluationPolicy.evaluate(NotificationCategory.SECURITY, false, false, true).allowed()).isTrue();
        assertThat(PreferenceEvaluationPolicy.evaluate(NotificationCategory.MARKETING, false, null, null).allowed()).isFalse();
        assertThat(PreferenceEvaluationPolicy.evaluate(NotificationCategory.ORDER, false, null, null).allowed()).isTrue();
        assertThat(PreferenceEvaluationPolicy.evaluate(NotificationCategory.ORDER, false, false, true).allowed()).isFalse();
    }
}
