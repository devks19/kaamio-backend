package com.core.main.features.payment.infrastructure.persistence.repository;

import com.core.main.features.payment.infrastructure.persistence.entity.PaymentTransactionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface JpaPaymentTransactionRepository extends JpaRepository<PaymentTransactionEntity, UUID> {

    List<PaymentTransactionEntity> findByPaymentIdOrderByCreatedAtDesc(UUID paymentId);
}
