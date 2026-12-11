package com.auth.main.features.rbac.infrastructure.persistence.repository;

import com.auth.main.features.rbac.infrastructure.persistence.entity.RoleEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface JpaRoleRepository extends JpaRepository<RoleEntity, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM RoleEntity r WHERE r.id = :roleId")
    Optional<RoleEntity> findByIdForUpdate(@Param("roleId") UUID roleId);

    Optional<RoleEntity> findByNameIgnoreCase(String name);

    boolean existsByNameIgnoreCase(String name);

    List<RoleEntity> findByIdIn(Collection<UUID> ids);
}
