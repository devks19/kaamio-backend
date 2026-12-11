package com.core.main.features.payment.application.service;

import com.core.main.infrastructure.config.CoreProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Periodically reconciles uncertain REQUIRES_RECONCILIATION payments against remote gateways.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PaymentReconciliationScheduler {

    private final PaymentService paymentService;
    private final CoreProperties coreProperties;

    @Scheduled(fixedDelayString = "${app.core.payment.reconciliation-poll-interval-ms:30000}")
    public void runReconciliationSweep() {
        if (!coreProperties.getPayment().isReconciliationEnabled()) {
            return;
        }
        int reconciled = paymentService.reconcilePendingPayments();
        if (reconciled > 0) {
            log.info("Reconciled {} uncertain payment(s)", reconciled);
        }
    }
}
