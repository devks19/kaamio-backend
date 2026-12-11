package com.core.main.features.assignment.infrastructure.persistence.repository;

import com.core.main.features.assignment.infrastructure.persistence.entity.ProviderServiceCapabilityEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface JpaProviderCapabilityRepository
        extends JpaRepository<ProviderServiceCapabilityEntity, ProviderServiceCapabilityEntity.CapabilityId> {

    boolean existsByIdProviderIdAndIdServiceId(UUID providerId, UUID serviceId);

    void deleteByIdProviderId(UUID providerId);

    List<ProviderServiceCapabilityEntity> findByIdProviderId(UUID providerId);
}
