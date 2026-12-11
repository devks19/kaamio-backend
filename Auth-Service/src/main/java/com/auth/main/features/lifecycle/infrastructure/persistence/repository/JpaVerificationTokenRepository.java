package com.auth.main.features.lifecycle.infrastructure.persistence.repository;

import com.auth.main.features.lifecycle.domain.enums.VerificationTokenType;
import com.auth.main.features.lifecycle.infrastructure.persistence.entity.VerificationTokenEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface JpaVerificationTokenRepository extends JpaRepository<VerificationTokenEntity, UUID> {

    Optional<VerificationTokenEntity> findByTokenHash(String tokenHash);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE VerificationTokenEntity v
            SET v.invalidatedAt = :now
            WHERE v.userId = :userId
              AND v.tokenType = :tokenType
              AND v.consumedAt IS NULL
              AND v.invalidatedAt IS NULL
            """)
    int invalidateActiveTokens(
            @Param("userId") UUID userId,
            @Param("tokenType") VerificationTokenType tokenType,
            @Param("now") Instant now
    );

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE VerificationTokenEntity v
            SET v.consumedAt = :now
            WHERE v.id = :id
              AND v.tokenType = :tokenType
              AND v.consumedAt IS NULL
              AND v.invalidatedAt IS NULL
              AND v.expiresAt > :now
            """)
    int consumeTokenAtomically(
            @Param("id") UUID id,
            @Param("tokenType") VerificationTokenType tokenType,
            @Param("now") Instant now
    );

    @Modifying
    @Query("""
            DELETE FROM VerificationTokenEntity v
            WHERE v.expiresAt < :expiredBefore
               OR (v.consumedAt IS NOT NULL AND v.consumedAt < :settledBefore)
               OR (v.invalidatedAt IS NOT NULL AND v.invalidatedAt < :settledBefore)
            """)
    int purgeExpiredOrSettledTokens(
            @Param("expiredBefore") Instant expiredBefore,
            @Param("settledBefore") Instant settledBefore
    );
}
