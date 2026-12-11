package com.notification.main.features.notification.application.service;

import com.notification.main.infrastructure.config.NotificationProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class NotificationDeliveryScheduler {

    private final NotificationDeliveryService deliveryService;
    private final NotificationProperties properties;

    @Scheduled(fixedDelayString = "${app.notification.delivery.poll-interval-ms:5000}")
    public void pollAndDeliver() {
        if (!properties.getDelivery().isSchedulerEnabled()) {
            return;
        }
        int recovered = deliveryService.recoverStuckProcessingNotifications();
        if (recovered > 0) {
            log.warn("Recovered {} stuck PROCESSING notification(s)", recovered);
        }
        deliveryService.processDueNotifications();
    }

    @Scheduled(fixedDelayString = "${app.notification.delivery.cleanup-interval-ms:3600000}")
    public void cleanupHistory() {
        if (!properties.getDelivery().isSchedulerEnabled()) {
            return;
        }
        int purged = deliveryService.purgeExpiredHistory();
        if (purged > 0) {
            log.info("Purged {} expired terminal notification record(s)", purged);
        }
    }
}
