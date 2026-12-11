package com.core.main.features.assignment.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.io.Serializable;
import java.util.UUID;

@Entity
@Table(name = "provider_service_capabilities")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class ProviderServiceCapabilityEntity {

    @EmbeddedId
    private CapabilityId id;

    @Embeddable
    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @EqualsAndHashCode
    public static class CapabilityId implements Serializable {

        @Column(name = "provider_id", nullable = false)
        private UUID providerId;

        @Column(name = "service_id", nullable = false)
        private UUID serviceId;
    }
}
