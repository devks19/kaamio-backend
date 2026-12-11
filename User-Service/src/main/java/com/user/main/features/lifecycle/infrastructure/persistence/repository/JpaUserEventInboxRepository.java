package com.user.main.features.lifecycle.infrastructure.persistence.repository;

import com.user.main.features.lifecycle.infrastructure.persistence.entity.UserEventInboxEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface JpaUserEventInboxRepository extends JpaRepository<UserEventInboxEntity, UUID> {

    boolean existsByEventId(String eventId);
}
