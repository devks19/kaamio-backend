package com.core.main.features.payment.infrastructure.persistence.repository;

import com.core.main.features.payment.infrastructure.persistence.entity.PaymentWebhookEventEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface JpaPaymentWebhookEventRepository extends JpaRepository<PaymentWebhookEventEntity, UUID> {

    boolean existsByProviderIgnoreCaseAndProviderEventId(String provider, String providerEventId);
}
