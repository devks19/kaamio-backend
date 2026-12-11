package com.notification.main.features.notification.infrastructure.persistence.entity;

import com.notification.main.features.notification.domain.enums.DeliveryStatus;
import com.notification.main.features.notification.domain.enums.FailureClassification;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "notification_attempts")
@Getter
@Setter
@NoArgsConstructor
public class NotificationAttemptEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "notification_id", nullable = false, updatable = false)
    private UUID notificationId;

    @Column(name = "attempt_number", nullable = false, updatable = false)
    private int attemptNumber;

    @Column(name = "provider_name", nullable = false, length = 40)
    private String providerName;

    @Enumerated(EnumType.STRING)
    @Column(name = "outcome_status", nullable = false, length = 24)
    private DeliveryStatus outcomeStatus;

    @Column(name = "provider_reference_id", length = 160)
    private String providerReferenceId;

    @Enumerated(EnumType.STRING)
    @Column(name = "failure_classification", nullable = false, length = 40)
    private FailureClassification failureClassification = FailureClassification.NONE;

    @Column(name = "error_code", length = 64)
    private String errorCode;

    @Column(name = "error_message", length = 500)
    private String errorMessage;

    @Column(name = "latency_ms", nullable = false)
    private long latencyMs;

    @Column(name = "attempted_at", nullable = false, updatable = false)
    private Instant attemptedAt;

    @PrePersist
    void onCreate() {
        if (this.id == null) {
            this.id = UUID.randomUUID();
        }
        if (this.attemptedAt == null) {
            this.attemptedAt = Instant.now();
        }
    }
}
