package com.auth.main.features.rbac.infrastructure.persistence.repository;

import com.auth.main.features.rbac.infrastructure.persistence.entity.RolePermissionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface JpaRolePermissionRepository extends JpaRepository<RolePermissionEntity, RolePermissionEntity.RolePermissionId> {

    boolean existsByIdPermissionId(UUID permissionId);

    @Query("""
            SELECT p.code
            FROM RolePermissionEntity rp
            JOIN PermissionEntity p ON p.id = rp.id.permissionId
            WHERE rp.id.roleId = :roleId
            ORDER BY p.code ASC
            """)
    List<String> findPermissionCodesByRoleId(@Param("roleId") UUID roleId);

    @Query("""
            SELECT rp.id.roleId AS roleId, p.code AS code
            FROM RolePermissionEntity rp
            JOIN PermissionEntity p ON p.id = rp.id.permissionId
            WHERE rp.id.roleId IN :roleIds
            ORDER BY p.code ASC
            """)
    List<RolePermissionCodeRow> findPermissionCodesByRoleIds(@Param("roleIds") Collection<UUID> roleIds);

    @Modifying(flushAutomatically = true, clearAutomatically = false)
    @Query("DELETE FROM RolePermissionEntity rp WHERE rp.id.roleId = :roleId")
    int deleteAllByRoleId(@Param("roleId") UUID roleId);

    interface RolePermissionCodeRow {
        UUID getRoleId();
        String getCode();
    }
}
