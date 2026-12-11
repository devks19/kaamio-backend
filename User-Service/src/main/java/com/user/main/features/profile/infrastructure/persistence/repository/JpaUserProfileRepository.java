package com.user.main.features.profile.infrastructure.persistence.repository;

import com.user.main.features.profile.api.dto.response.UserProfileSummaryResponse;
import com.user.main.features.profile.domain.enums.AccountLifecycleState;
import com.user.main.features.profile.domain.enums.ProfileStatus;
import com.user.main.features.profile.infrastructure.persistence.entity.UserProfileEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface JpaUserProfileRepository extends JpaRepository<UserProfileEntity, UUID> {

    Optional<UserProfileEntity> findByAuthUserId(UUID authUserId);

    boolean existsByAuthUserId(UUID authUserId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM UserProfileEntity u WHERE u.authUserId = :authUserId")
    Optional<UserProfileEntity> findByAuthUserIdForUpdate(@Param("authUserId") UUID authUserId);

    @Query("""
            SELECT new com.user.main.features.profile.api.dto.response.UserProfileSummaryResponse(
                u.authUserId,
                u.primaryEmail,
                u.firstName,
                u.lastName,
                u.displayName,
                u.accountStatus,
                u.emailVerified,
                u.profileStatus,
                u.profileCompleted,
                u.completionPercentage,
                u.visibility,
                u.createdAt,
                u.updatedAt
            )
            FROM UserProfileEntity u
            WHERE (:profileStatus IS NULL OR u.profileStatus = :profileStatus)
              AND (:accountStatus IS NULL OR u.accountStatus = :accountStatus)
              AND (:hasSearch = false
                   OR LOWER(COALESCE(u.displayName, '')) LIKE :searchPattern
                   OR LOWER(COALESCE(u.firstName, '')) LIKE :searchPattern
                   OR LOWER(COALESCE(u.lastName, '')) LIKE :searchPattern
                   OR LOWER(COALESCE(u.primaryEmail, '')) LIKE :searchPattern)
            """)
    Page<UserProfileSummaryResponse> searchProfileSummaries(
            @Param("profileStatus") ProfileStatus profileStatus,
            @Param("accountStatus") AccountLifecycleState accountStatus,
            @Param("hasSearch") boolean hasSearch,
            @Param("searchPattern") String searchPattern,
            Pageable pageable
    );

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE UserProfileEntity u
            SET u.profileStatus = :targetStatus,
                u.version = u.version + 1,
                u.updatedAt = :now
            WHERE u.authUserId = :authUserId
              AND u.profileStatus <> :targetStatus
            """)
    int updateProfileStatusAtomically(
            @Param("authUserId") UUID authUserId,
            @Param("targetStatus") ProfileStatus targetStatus,
            @Param("now") Instant now
    );
}
