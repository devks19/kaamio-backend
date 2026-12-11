package com.core.main.features.order.infrastructure.persistence.repository;

import com.core.main.features.order.infrastructure.persistence.entity.OrderStatusHistoryEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface JpaOrderStatusHistoryRepository extends JpaRepository<OrderStatusHistoryEntity, UUID> {

    Page<OrderStatusHistoryEntity> findByOrderIdOrderByChangedAtDesc(UUID orderId, Pageable pageable);
}
