package com.core.main.features.order.infrastructure.persistence.repository;

import com.core.main.features.order.infrastructure.persistence.entity.OrderItemEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface JpaOrderItemRepository extends JpaRepository<OrderItemEntity, UUID> {

    List<OrderItemEntity> findByOrderIdOrderByCreatedAtAsc(UUID orderId);

    Optional<OrderItemEntity> findByIdAndOrderId(UUID id, UUID orderId);

    long countByOrderId(UUID orderId);
}
