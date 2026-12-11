package com.notification.main.features.notification.application.service;

import com.notification.main.features.delivery.application.port.out.NotificationProviderPort;
import com.notification.main.features.delivery.application.service.NotificationChannelRouter;
import com.notification.main.features.notification.domain.enums.DeliveryStatus;
import com.notification.main.features.notification.domain.enums.FailureClassification;
import com.notification.main.features.notification.domain.policy.DeliveryStateTransitionPolicy;
import com.notification.main.features.notification.domain.policy.RetryPolicy;
import com.notification.main.features.notification.infrastructure.persistence.entity.NotificationAttemptEntity;
import com.notification.main.features.notification.infrastructure.persistence.entity.NotificationEntity;
import com.notification.main.features.notification.infrastructure.persistence.repository.JpaNotificationAttemptRepository;
import com.notification.main.features.notification.infrastructure.persistence.repository.JpaNotificationRepository;
import com.notification.main.features.preference.application.service.NotificationPreferenceService;
import com.notification.main.features.preference.domain.policy.PreferenceEvaluationPolicy;
import com.notification.main.infrastructure.config.NotificationProperties;
import com.notification.main.infrastructure.observability.NotificationMetrics;
import com.notification.main.shared.constants.SecurityConstants;
import com.notification.main.shared.utility.SensitiveDataRedactor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Concurrency-safe notification delivery worker.
 * Claims due notifications atomically, executes external provider calls OUTSIDE DB transactions,
 * and finalizes outcomes + retry backoff in short atomic write transactions.
 */
@Slf4j
@Service
public class NotificationDeliveryService implements DisposableBean {

    private static final Set<DeliveryStatus> PENDING_QUEUE_STATUSES = Set.of(
            DeliveryStatus.PENDING,
            DeliveryStatus.RETRY_SCHEDULED
    );
    private static final Set<DeliveryStatus> TERMINAL_STATUSES = Set.of(
            DeliveryStatus.DELIVERED,
            DeliveryStatus.FAILED,
            DeliveryStatus.EXPIRED,
            DeliveryStatus.CANCELLED
    );

    private final JpaNotificationRepository notificationRepository;
    private final JpaNotificationAttemptRepository attemptRepository;
    private final NotificationChannelRouter channelRouter;
    private final NotificationPreferenceService preferenceService;
    private final NotificationProperties properties;
    private final NotificationMetrics metrics;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;
    private final ExecutorService workerPool;
    private final String workerInstanceId = "worker-" + UUID.randomUUID().toString().substring(0, 8);

    public NotificationDeliveryService(
            JpaNotificationRepository notificationRepository,
            JpaNotificationAttemptRepository attemptRepository,
            NotificationChannelRouter channelRouter,
            NotificationPreferenceService preferenceService,
            NotificationProperties properties,
            NotificationMetrics metrics,
            TransactionTemplate transactionTemplate,
            Clock clock
    ) {
        this.notificationRepository = notificationRepository;
        this.attemptRepository = attemptRepository;
        this.channelRouter = channelRouter;
        this.preferenceService = preferenceService;
        this.properties = properties;
        this.metrics = metrics;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
        this.workerPool = Executors.newFixedThreadPool(Math.max(properties.getDelivery().getWorkerThreads(), 2));
    }

    public int processDueNotifications() {
        Instant now = clock.instant();
        long pendingCount = notificationRepository.countByStatusIn(PENDING_QUEUE_STATUSES);
        metrics.updatePendingCount(pendingCount);

        List<UUID> dueIds = notificationRepository.findDueNotificationIds(
                now, PageRequest.of(0, Math.max(properties.getDelivery().getBatchSize(), 1))
        );
        if (dueIds.isEmpty()) {
            return 0;
        }

        AtomicInteger processed = new AtomicInteger(0);
        List<CompletableFuture<Void>> futures = new ArrayList<>(dueIds.size());
        for (UUID id : dueIds) {
            futures.add(CompletableFuture.runAsync(() -> {
                if (claimAndDeliver(id, workerInstanceId)) {
                    processed.incrementAndGet();
                }
            }, workerPool));
        }
        CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();
        metrics.updatePendingCount(notificationRepository.countByStatusIn(PENDING_QUEUE_STATUSES));
        return processed.get();
    }

    public boolean claimAndDeliver(UUID notificationId, String claimingWorkerId) {
        ClaimedWork claimed = transactionTemplate.execute(tx -> {
            Instant now = clock.instant();
            int updated = notificationRepository.claimForProcessing(notificationId, claimingWorkerId, now);
            if (updated == 0) {
                return null;
            }
            NotificationEntity entity = notificationRepository.findById(notificationId).orElse(null);
            if (entity == null) {
                return null;
            }
            return new ClaimedWork(
                    entity.getId(),
                    entity.getNotificationReference(),
                    entity.getRecipientUserId(),
                    entity.getRecipientAddress(),
                    entity.getChannel(),
                    entity.getCategory(),
                    entity.isMandatory(),
                    entity.getRenderedSubject(),
                    entity.getRenderedBody(),
                    entity.getScheduledAt(),
                    entity.getExpiresAt(),
                    entity.getAttemptCount(),
                    entity.getMaxAttempts(),
                    entity.getCorrelationId()
            );
        });

        if (claimed == null) {
            return false;
        }

        if (claimed.correlationId() != null) {
            MDC.put(SecurityConstants.MDC_TRACE_ID, claimed.correlationId());
        }
        try {
            Instant now = clock.instant();
            if (claimed.expiresAt() != null && !claimed.expiresAt().isAfter(now)) {
                markTerminalWithoutProvider(claimed.id(), DeliveryStatus.EXPIRED, "NOTIFICATION_EXPIRED",
                        "Notification expired prior to provider dispatch");
                return true;
            }

            PreferenceEvaluationPolicy.PreferenceDecision decision = preferenceService.evaluateDeliveryPermission(
                    claimed.recipientUserId(), claimed.channel(), claimed.category(), claimed.mandatory()
            );
            if (!decision.allowed()) {
                markTerminalWithoutProvider(claimed.id(), DeliveryStatus.CANCELLED, "SUPPRESSED_BY_PREFERENCE",
                        decision.reason());
                return true;
            }

            if (claimed.scheduledAt() != null && !now.isBefore(claimed.scheduledAt())) {
                metrics.recordQueueLatency(Duration.between(claimed.scheduledAt(), now));
            }

            // Blocking provider call MUST remain outside database transaction boundaries
            NotificationProviderPort.ProviderSendResult result = channelRouter.dispatch(
                    new NotificationProviderPort.ProviderSendCommand(
                            claimed.id(),
                            claimed.reference(),
                            claimed.recipientAddress(),
                            claimed.channel(),
                            claimed.subject(),
                            claimed.body(),
                            claimed.correlationId()
                    )
            );

            finalizeAttempt(claimed.id(), result);
            return true;
        } finally {
            MDC.remove(SecurityConstants.MDC_TRACE_ID);
        }
    }

    public int recoverStuckProcessingNotifications() {
        Instant staleBefore = clock.instant().minus(properties.getDelivery().getProcessingTimeout());
        List<UUID> stuckIds = notificationRepository.findStuckProcessingIds(
                staleBefore, PageRequest.of(0, Math.max(properties.getDelivery().getBatchSize(), 1))
        );
        int recovered = 0;
        for (UUID id : stuckIds) {
            Boolean didRecover = transactionTemplate.execute(tx -> {
                NotificationEntity entity = notificationRepository.findByIdForUpdate(id).orElse(null);
                if (entity == null || entity.getStatus() != DeliveryStatus.PROCESSING) {
                    return false;
                }
                Instant now = clock.instant();
                if (entity.getClaimedAt() == null || !entity.getClaimedAt().isBefore(now.minus(properties.getDelivery().getProcessingTimeout()))) {
                    return false;
                }
                entity.setClaimedBy(null);
                entity.setClaimedAt(null);
                if (entity.getAttemptCount() < entity.getMaxAttempts()) {
                    entity.setStatus(DeliveryStatus.RETRY_SCHEDULED);
                    entity.setNextRetryAt(now);
                    entity.setFailureCode("WORKER_INTERRUPTED");
                    entity.setFailureReason("Recovered notification after interrupted worker processing");
                    metrics.incrementRetried();
                } else {
                    entity.setStatus(DeliveryStatus.UNKNOWN);
                    entity.setNextRetryAt(null);
                    entity.setFailureCode("WORKER_INTERRUPTED");
                    entity.setFailureReason("Worker interrupted after maximum attempts; outcome unknown");
                    metrics.incrementFailed();
                }
                notificationRepository.saveAndFlush(entity);
                return true;
            });
            if (Boolean.TRUE.equals(didRecover)) {
                recovered++;
            }
        }
        return recovered;
    }

    public int purgeExpiredHistory() {
        int retentionDays = Math.max(properties.getDelivery().getRetentionDays(), 1);
        Instant cutoff = clock.instant().minus(retentionDays, ChronoUnit.DAYS);
        List<UUID> ids = notificationRepository.findTerminalIdsBefore(
                TERMINAL_STATUSES, cutoff, PageRequest.of(0, 200)
        );
        if (ids.isEmpty()) {
            return 0;
        }
        Integer deleted = transactionTemplate.execute(tx -> notificationRepository.deleteBatchByIds(ids));
        return deleted != null ? deleted : 0;
    }

    private void markTerminalWithoutProvider(UUID notificationId, DeliveryStatus targetStatus, String code, String reason) {
        transactionTemplate.executeWithoutResult(tx -> {
            NotificationEntity entity = notificationRepository.findByIdForUpdate(notificationId).orElse(null);
            if (entity == null || entity.getStatus() != DeliveryStatus.PROCESSING) {
                return;
            }
            DeliveryStateTransitionPolicy.validateTransition(entity.getStatus(), targetStatus);
            entity.setStatus(targetStatus);
            entity.setClaimedBy(null);
            entity.setClaimedAt(null);
            entity.setNextRetryAt(null);
            entity.setFailureCode(code);
            entity.setFailureReason(SensitiveDataRedactor.sanitizeErrorMessage(reason, 480));
            notificationRepository.saveAndFlush(entity);
            metrics.incrementProcessed();
        });
    }

    private void finalizeAttempt(UUID notificationId, NotificationProviderPort.ProviderSendResult result) {
        transactionTemplate.executeWithoutResult(tx -> {
            NotificationEntity entity = notificationRepository.findByIdForUpdate(notificationId).orElse(null);
            if (entity == null || entity.getStatus() != DeliveryStatus.PROCESSING) {
                return;
            }
            Instant now = clock.instant();
            int nextAttempt = entity.getAttemptCount() + 1;
            entity.setAttemptCount(nextAttempt);
            entity.setLastAttemptAt(now);
            entity.setClaimedBy(null);
            entity.setClaimedAt(null);
            entity.setProviderName(result.providerName());

            DeliveryStatus finalStatus;
            if (result.succeeded()) {
                DeliveryStatus providerStatus = result.status() != null ? result.status() : DeliveryStatus.SENT;
                DeliveryStateTransitionPolicy.validateTransition(DeliveryStatus.PROCESSING, providerStatus);
                finalStatus = providerStatus;
                entity.setStatus(providerStatus);
                entity.setProviderReferenceId(result.providerReferenceId());
                entity.setFailureCode(null);
                entity.setFailureReason(null);
                entity.setNextRetryAt(null);
                if (providerStatus == DeliveryStatus.DELIVERED) {
                    entity.setDeliveredAt(now);
                }
                metrics.incrementDelivered();
            } else if (RetryPolicy.shouldRetry(result.failureClassification(), nextAttempt, entity.getMaxAttempts())) {
                Duration backoff = RetryPolicy.computeBackoffDelay(
                        nextAttempt,
                        properties.getDelivery().getInitialBackoffSeconds(),
                        properties.getDelivery().getMaxBackoffSeconds(),
                        properties.getDelivery().getBackoffMultiplier(),
                        properties.getDelivery().getJitterRatio()
                );
                DeliveryStateTransitionPolicy.validateTransition(DeliveryStatus.PROCESSING, DeliveryStatus.RETRY_SCHEDULED);
                finalStatus = DeliveryStatus.RETRY_SCHEDULED;
                entity.setStatus(DeliveryStatus.RETRY_SCHEDULED);
                entity.setNextRetryAt(now.plus(backoff));
                entity.setFailureCode(result.errorCode());
                entity.setFailureReason(SensitiveDataRedactor.sanitizeErrorMessage(result.errorMessage(), 480));
                metrics.incrementRetried();
            } else {
                DeliveryStatus terminalFailStatus = result.failureClassification() == FailureClassification.TIMEOUT
                        ? DeliveryStatus.UNKNOWN
                        : DeliveryStatus.FAILED;
                DeliveryStateTransitionPolicy.validateTransition(DeliveryStatus.PROCESSING, terminalFailStatus);
                finalStatus = terminalFailStatus;
                entity.setStatus(terminalFailStatus);
                entity.setNextRetryAt(null);
                entity.setFailureCode(result.errorCode());
                entity.setFailureReason(SensitiveDataRedactor.sanitizeErrorMessage(result.errorMessage(), 480));
                metrics.incrementFailed();
            }

            notificationRepository.saveAndFlush(entity);

            NotificationAttemptEntity attempt = new NotificationAttemptEntity();
            attempt.setId(UUID.randomUUID());
            attempt.setNotificationId(entity.getId());
            attempt.setAttemptNumber(nextAttempt);
            attempt.setProviderName(result.providerName() != null ? result.providerName() : "UNKNOWN");
            attempt.setOutcomeStatus(finalStatus);
            attempt.setProviderReferenceId(result.providerReferenceId());
            attempt.setFailureClassification(result.failureClassification());
            attempt.setErrorCode(result.errorCode());
            attempt.setErrorMessage(SensitiveDataRedactor.sanitizeErrorMessage(result.errorMessage(), 480));
            attempt.setLatencyMs(result.latencyMs());
            attempt.setAttemptedAt(now);
            attemptRepository.saveAndFlush(attempt);
            metrics.incrementProcessed();
        });
    }

    @Override
    public void destroy() {
        workerPool.shutdownNow();
    }

    private record ClaimedWork(
            UUID id,
            String reference,
            UUID recipientUserId,
            String recipientAddress,
            com.notification.main.features.notification.domain.enums.NotificationChannel channel,
            com.notification.main.features.notification.domain.enums.NotificationCategory category,
            boolean mandatory,
            String subject,
            String body,
            Instant scheduledAt,
            Instant expiresAt,
            int attemptCount,
            int maxAttempts,
            String correlationId
    ) {
    }
}
