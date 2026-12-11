package com.user.main.features.contact.infrastructure.persistence.repository;

import com.user.main.features.contact.infrastructure.persistence.entity.UserContactEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface JpaUserContactRepository extends JpaRepository<UserContactEntity, UUID> {

    @Query("""
            SELECT c
            FROM UserContactEntity c
            JOIN UserProfileEntity p ON p.id = c.userProfileId
            WHERE p.authUserId = :authUserId
            """)
    Optional<UserContactEntity> findByAuthUserId(@Param("authUserId") UUID authUserId);
}
