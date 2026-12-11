package com.user.main.features.contact.infrastructure.persistence.repository;

import com.user.main.features.contact.infrastructure.persistence.entity.UserPreferenceEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface JpaUserPreferenceRepository extends JpaRepository<UserPreferenceEntity, UUID> {

    @Query("""
            SELECT pr
            FROM UserPreferenceEntity pr
            JOIN UserProfileEntity p ON p.id = pr.userProfileId
            WHERE p.authUserId = :authUserId
            """)
    Optional<UserPreferenceEntity> findByAuthUserId(@Param("authUserId") UUID authUserId);
}
