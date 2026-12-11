package com.auth.main.features.rbac.infrastructure.persistence.repository;

import com.auth.main.features.rbac.infrastructure.persistence.entity.PermissionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface JpaPermissionRepository extends JpaRepository<PermissionEntity, UUID> {

    Optional<PermissionEntity> findByCodeIgnoreCase(String code);

    boolean existsByCodeIgnoreCase(String code);

    boolean existsByResourceIgnoreCaseAndActionIgnoreCase(String resource, String action);

    List<PermissionEntity> findByIdIn(Collection<UUID> ids);

    List<PermissionEntity> findByCodeIn(Collection<String> codes);
}
