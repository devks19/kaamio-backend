package com.core.main.features.lifecycle.infrastructure.persistence.repository;

import com.core.main.features.lifecycle.infrastructure.persistence.entity.CoreEventInboxEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface JpaCoreEventInboxRepository extends JpaRepository<CoreEventInboxEntity, UUID> {

    boolean existsByEventId(String eventId);
}
