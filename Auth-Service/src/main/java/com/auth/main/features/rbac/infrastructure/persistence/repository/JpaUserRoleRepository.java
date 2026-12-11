package com.auth.main.features.rbac.infrastructure.persistence.repository;

import com.auth.main.features.rbac.infrastructure.persistence.entity.UserRoleEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface JpaUserRoleRepository extends JpaRepository<UserRoleEntity, UserRoleEntity.UserRoleId> {

    boolean existsByIdRoleId(UUID roleId);

    @Query("SELECT ur.id.userId FROM UserRoleEntity ur WHERE ur.id.roleId = :roleId")
    List<UUID> findUserIdsByRoleId(@Param("roleId") UUID roleId);

    @Query("""
            SELECT r.id AS roleId, r.name AS roleName, r.hierarchyLevel AS hierarchyLevel
            FROM UserRoleEntity ur
            JOIN RoleEntity r ON r.id = ur.id.roleId
            WHERE ur.id.userId = :userId
            ORDER BY r.hierarchyLevel DESC, r.name ASC
            """)
    List<UserRoleSummaryRow> findAssignedRolesByUserId(@Param("userId") UUID userId);

    @Query("""
            SELECT r.name AS roleName, r.hierarchyLevel AS hierarchyLevel, p.code AS permissionCode
            FROM UserRoleEntity ur
            JOIN RoleEntity r ON r.id = ur.id.roleId
            LEFT JOIN RolePermissionEntity rp ON rp.id.roleId = r.id
            LEFT JOIN PermissionEntity p ON p.id = rp.id.permissionId
            WHERE ur.id.userId = :userId
            """)
    List<EffectiveAuthorityRow> findEffectiveAuthoritiesByUserId(@Param("userId") UUID userId);

    @Modifying(flushAutomatically = true, clearAutomatically = false)
    @Query("DELETE FROM UserRoleEntity ur WHERE ur.id.userId = :userId")
    int deleteAllByUserId(@Param("userId") UUID userId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("DELETE FROM UserRoleEntity ur WHERE ur.id.userId = :userId AND ur.id.roleId = :roleId")
    int deleteByUserIdAndRoleId(@Param("userId") UUID userId, @Param("roleId") UUID roleId);

    interface UserRoleSummaryRow {
        UUID getRoleId();
        String getRoleName();
        int getHierarchyLevel();
    }

    interface EffectiveAuthorityRow {
        String getRoleName();
        int getHierarchyLevel();
        String getPermissionCode();
    }
}
