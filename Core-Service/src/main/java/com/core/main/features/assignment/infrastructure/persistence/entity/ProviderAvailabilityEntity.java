package com.core.main.features.assignment.infrastructure.persistence.entity;

import com.core.main.features.assignment.domain.enums.ProviderSourceType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "provider_availability")
@Getter
@Setter
@NoArgsConstructor
public class ProviderAvailabilityEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "provider_id", nullable = false, unique = true)
    private UUID providerId;

    @Enumerated(EnumType.STRING)
    @Column(name = "source_type", nullable = false, length = 32)
    private ProviderSourceType sourceType;

    @Column(name = "provider_code", length = 40)
    private String providerCode;

    @Column(name = "display_name", nullable = false, length = 160)
    private String displayName;

    @Column(name = "account_active", nullable = false)
    private boolean accountActive = true;

    @Column(name = "available", nullable = false)
    private boolean available = true;

    @Column(name = "latitude")
    private Double latitude;

    @Column(name = "longitude")
    private Double longitude;

    @Column(name = "service_radius_km", nullable = false)
    private double serviceRadiusKm = 25.0;

    @Column(name = "active_assignment_count", nullable = false)
    private int activeAssignmentCount;

    @Column(name = "max_concurrent_orders", nullable = false)
    private int maxConcurrentOrders = 3;

    @Column(name = "rating", nullable = false, precision = 3, scale = 2)
    private BigDecimal rating = new BigDecimal("5.00");

    @Column(name = "last_synced_at")
    private Instant lastSyncedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    void onCreate() {
        if (this.id == null) {
            this.id = UUID.randomUUID();
        }
        Instant now = Instant.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        this.updatedAt = Instant.now();
    }
}
