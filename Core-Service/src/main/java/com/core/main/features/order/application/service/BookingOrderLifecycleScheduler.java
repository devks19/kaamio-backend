package com.core.main.features.order.application.service;

import com.core.main.infrastructure.config.CoreProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Periodically sweeps unconfirmed bookings whose expiresAt window has elapsed.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BookingOrderLifecycleScheduler {

    private final BookingOrderService bookingOrderService;
    private final CoreProperties coreProperties;

    @Scheduled(fixedDelayString = "${app.core.order.expiry-poll-interval-ms:30000}")
    public void runExpirySweep() {
        if (!coreProperties.getOrder().isExpirySweepEnabled()) {
            return;
        }
        int expired = bookingOrderService.expireOverdueBookings();
        if (expired > 0) {
            log.info("Expired {} overdue unconfirmed bookings", expired);
        }
    }
}
