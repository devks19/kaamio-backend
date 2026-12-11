package com.auth.main.features.authentication.infrastructure.persistence.repository;

import com.auth.main.features.authentication.domain.enums.TokenRevocationReason;
import com.auth.main.features.authentication.infrastructure.persistence.entity.RefreshTokenEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface JpaRefreshTokenRepository extends JpaRepository<RefreshTokenEntity, UUID> {

    Optional<RefreshTokenEntity> findByTokenHash(String tokenHash);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE RefreshTokenEntity r
            SET r.revokedAt = :now,
                r.revocationReason = com.auth.main.features.authentication.domain.enums.TokenRevocationReason.ROTATED,
                r.replacedByTokenHash = :replacedByTokenHash,
                r.version = r.version + 1
            WHERE r.id = :id
              AND r.revokedAt IS NULL
              AND r.version = :expectedVersion
            """)
    int rotateAtomically(
            @Param("id") UUID id,
            @Param("expectedVersion") long expectedVersion,
            @Param("now") Instant now,
            @Param("replacedByTokenHash") String replacedByTokenHash
    );

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE RefreshTokenEntity r
            SET r.revokedAt = :now,
                r.revocationReason = :reason,
                r.version = r.version + 1
            WHERE r.tokenHash = :tokenHash
              AND r.userId = :userId
              AND r.revokedAt IS NULL
            """)
    int revokeSingleTokenForUser(
            @Param("tokenHash") String tokenHash,
            @Param("userId") UUID userId,
            @Param("now") Instant now,
            @Param("reason") TokenRevocationReason reason
    );

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE RefreshTokenEntity r
            SET r.revokedAt = :now,
                r.revocationReason = :reason,
                r.version = r.version + 1
            WHERE r.familyId = :familyId
              AND r.revokedAt IS NULL
            """)
    int revokeFamily(
            @Param("familyId") UUID familyId,
            @Param("now") Instant now,
            @Param("reason") TokenRevocationReason reason
    );

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE RefreshTokenEntity r
            SET r.revokedAt = :now,
                r.revocationReason = :reason,
                r.version = r.version + 1
            WHERE r.userId = :userId
              AND r.revokedAt IS NULL
            """)
    int revokeAllActiveByUserId(
            @Param("userId") UUID userId,
            @Param("now") Instant now,
            @Param("reason") TokenRevocationReason reason
    );

    @Modifying
    @Query("""
            DELETE FROM RefreshTokenEntity r
            WHERE r.expiresAt < :expiredBefore
               OR (r.revokedAt IS NOT NULL AND r.revokedAt < :revokedBefore)
            """)
    int purgeExpiredOrRevokedTokens(
            @Param("expiredBefore") Instant expiredBefore,
            @Param("revokedBefore") Instant revokedBefore
    );
}
