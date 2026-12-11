package com.notification.main.features.lifecycle.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "notification_event_inbox")
@Getter
@Setter
@NoArgsConstructor
public class NotificationEventInboxEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "event_id", nullable = false, unique = true, length = 128)
    private String eventId;

    @Column(name = "event_type", nullable = false, length = 100)
    private String eventType;

    @Column(name = "event_version", nullable = false)
    private int eventVersion = 1;

    @Column(name = "source_service", nullable = false, length = 40)
    private String sourceService;

    @Column(name = "routing_key", length = 128)
    private String routingKey;

    @Column(name = "correlation_id", length = 64)
    private String correlationId;

    @Column(name = "payload", columnDefinition = "TEXT")
    private String payload;

    @Column(name = "processing_outcome", nullable = false, length = 32)
    private String processingOutcome = "PROCESSED";

    @Column(name = "processed_at", nullable = false, updatable = false)
    private Instant processedAt;

    @PrePersist
    void onCreate() {
        if (this.id == null) {
            this.id = UUID.randomUUID();
        }
        if (this.processedAt == null) {
            this.processedAt = Instant.now();
        }
    }
}
