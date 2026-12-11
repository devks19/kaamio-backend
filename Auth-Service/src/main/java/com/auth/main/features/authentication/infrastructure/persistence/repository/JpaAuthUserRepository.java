package com.auth.main.features.authentication.infrastructure.persistence.repository;

import com.auth.main.features.authentication.domain.enums.AccountStatus;
import com.auth.main.features.authentication.infrastructure.persistence.entity.AuthUserEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface JpaAuthUserRepository extends JpaRepository<AuthUserEntity, UUID> {

    Optional<AuthUserEntity> findByEmailIgnoreCase(String email);

    boolean existsByEmailIgnoreCase(String email);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM AuthUserEntity u WHERE u.id = :userId")
    Optional<AuthUserEntity> findByIdForUpdate(@Param("userId") UUID userId);

    @Query("SELECT u.status FROM AuthUserEntity u WHERE u.id = :userId")
    Optional<AccountStatus> findStatusById(@Param("userId") UUID userId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE AuthUserEntity u
            SET u.failedLoginAttempts = CASE
                    WHEN (u.lockedUntil IS NOT NULL AND u.lockedUntil <= :now) THEN 1
                    ELSE u.failedLoginAttempts + 1
                END,
                u.lockedUntil = CASE
                    WHEN (u.lockedUntil IS NOT NULL AND u.lockedUntil <= :now) THEN
                        CASE WHEN 1 >= :maxAttempts THEN :lockUntil ELSE NULL END
                    WHEN (u.failedLoginAttempts + 1 >= :maxAttempts) THEN :lockUntil
                    ELSE u.lockedUntil
                END,
                u.version = u.version + 1,
                u.updatedAt = :now
            WHERE u.id = :userId
            """)
    int recordFailedLoginAttempt(
            @Param("userId") UUID userId,
            @Param("maxAttempts") int maxAttempts,
            @Param("lockUntil") Instant lockUntil,
            @Param("now") Instant now
    );

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE AuthUserEntity u
            SET u.failedLoginAttempts = 0,
                u.lockedUntil = NULL,
                u.lastLoginAt = :now,
                u.version = u.version + 1,
                u.updatedAt = :now
            WHERE u.id = :userId
            """)
    int recordSuccessfulLogin(@Param("userId") UUID userId, @Param("now") Instant now);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE AuthUserEntity u
            SET u.passwordHash = :passwordHash,
                u.passwordChangedAt = :now,
                u.failedLoginAttempts = 0,
                u.lockedUntil = NULL,
                u.version = u.version + 1,
                u.updatedAt = :now
            WHERE u.id = :userId
            """)
    int updatePasswordHash(
            @Param("userId") UUID userId,
            @Param("passwordHash") String passwordHash,
            @Param("now") Instant now
    );

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE AuthUserEntity u
            SET u.emailVerified = true,
                u.emailVerifiedAt = COALESCE(u.emailVerifiedAt, :now),
                u.status = CASE
                    WHEN u.status = com.auth.main.features.authentication.domain.enums.AccountStatus.PENDING_VERIFICATION
                    THEN com.auth.main.features.authentication.domain.enums.AccountStatus.ACTIVE
                    ELSE u.status
                END,
                u.version = u.version + 1,
                u.updatedAt = :now
            WHERE u.id = :userId
              AND u.status IN (
                  com.auth.main.features.authentication.domain.enums.AccountStatus.PENDING_VERIFICATION,
                  com.auth.main.features.authentication.domain.enums.AccountStatus.ACTIVE
              )
            """)
    int markEmailVerifiedAndActivateIfPending(@Param("userId") UUID userId, @Param("now") Instant now);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE AuthUserEntity u
            SET u.status = com.auth.main.features.authentication.domain.enums.AccountStatus.ACTIVE,
                u.statusReason = :reason,
                u.failedLoginAttempts = 0,
                u.lockedUntil = NULL,
                u.version = u.version + 1,
                u.updatedAt = :now
            WHERE u.id = :userId
              AND u.status <> com.auth.main.features.authentication.domain.enums.AccountStatus.ACTIVE
            """)
    int activateAtomically(
            @Param("userId") UUID userId,
            @Param("reason") String reason,
            @Param("now") Instant now
    );

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE AuthUserEntity u
            SET u.status = com.auth.main.features.authentication.domain.enums.AccountStatus.SUSPENDED,
                u.statusReason = :reason,
                u.version = u.version + 1,
                u.updatedAt = :now
            WHERE u.id = :userId
              AND u.status IN (
                  com.auth.main.features.authentication.domain.enums.AccountStatus.ACTIVE,
                  com.auth.main.features.authentication.domain.enums.AccountStatus.PENDING_VERIFICATION
              )
            """)
    int suspendAtomically(
            @Param("userId") UUID userId,
            @Param("reason") String reason,
            @Param("now") Instant now
    );

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE AuthUserEntity u
            SET u.status = com.auth.main.features.authentication.domain.enums.AccountStatus.DEACTIVATED,
                u.statusReason = :reason,
                u.version = u.version + 1,
                u.updatedAt = :now
            WHERE u.id = :userId
              AND u.status <> com.auth.main.features.authentication.domain.enums.AccountStatus.DEACTIVATED
            """)
    int deactivateAtomically(
            @Param("userId") UUID userId,
            @Param("reason") String reason,
            @Param("now") Instant now
    );

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE AuthUserEntity u
            SET u.status = :targetStatus,
                u.statusReason = :reason,
                u.version = u.version + 1,
                u.updatedAt = :now
            WHERE u.id = :userId
            """)
    int updateAccountStatus(
            @Param("userId") UUID userId,
            @Param("targetStatus") AccountStatus targetStatus,
            @Param("reason") String reason,
            @Param("now") Instant now
    );
}
