package com.notification.main.features.notification.infrastructure.persistence.repository;

import com.notification.main.features.notification.domain.enums.DeliveryStatus;
import com.notification.main.features.notification.domain.enums.NotificationCategory;
import com.notification.main.features.notification.domain.enums.NotificationChannel;
import com.notification.main.features.notification.infrastructure.persistence.entity.NotificationEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface JpaNotificationRepository extends JpaRepository<NotificationEntity, UUID> {

    boolean existsByIdAndRecipientUserId(UUID id, UUID recipientUserId);

    Optional<NotificationEntity> findByIdempotencyKey(String idempotencyKey);

    Optional<NotificationEntity> findByEventId(String eventId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT n FROM NotificationEntity n WHERE n.id = :id")
    Optional<NotificationEntity> findByIdForUpdate(@Param("id") UUID id);

    @Query(value = "SELECT nextval('notification_ref_seq')", nativeQuery = true)
    Long nextNotificationSequence();

    @Query("""
            SELECT n.id FROM NotificationEntity n
            WHERE n.status IN (
                com.notification.main.features.notification.domain.enums.DeliveryStatus.PENDING,
                com.notification.main.features.notification.domain.enums.DeliveryStatus.RETRY_SCHEDULED
            )
              AND n.scheduledAt <= :now
              AND (n.nextRetryAt IS NULL OR n.nextRetryAt <= :now)
            ORDER BY n.scheduledAt ASC
            """)
    List<UUID> findDueNotificationIds(@Param("now") Instant now, Pageable pageable);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE NotificationEntity n
            SET n.status = com.notification.main.features.notification.domain.enums.DeliveryStatus.PROCESSING,
                n.claimedBy = :workerId,
                n.claimedAt = :now,
                n.updatedAt = :now,
                n.version = n.version + 1
            WHERE n.id = :id
              AND n.status IN (
                  com.notification.main.features.notification.domain.enums.DeliveryStatus.PENDING,
                  com.notification.main.features.notification.domain.enums.DeliveryStatus.RETRY_SCHEDULED
              )
            """)
    int claimForProcessing(
            @Param("id") UUID id,
            @Param("workerId") String workerId,
            @Param("now") Instant now
    );

    @Query("""
            SELECT n.id FROM NotificationEntity n
            WHERE n.status = com.notification.main.features.notification.domain.enums.DeliveryStatus.PROCESSING
              AND n.claimedAt < :staleBefore
            ORDER BY n.claimedAt ASC
            """)
    List<UUID> findStuckProcessingIds(@Param("staleBefore") Instant staleBefore, Pageable pageable);

    long countByStatusIn(Collection<DeliveryStatus> statuses);

    @Query("""
            SELECT n FROM NotificationEntity n
            WHERE (:hasRecipientUserId = false OR n.recipientUserId = :recipientUserId)
              AND (:hasChannel = false OR n.channel = :channel)
              AND (:hasCategory = false OR n.category = :category)
              AND (:hasStatus = false OR n.status = :status)
            """)
    Page<NotificationEntity> searchNotifications(
            @Param("hasRecipientUserId") boolean hasRecipientUserId,
            @Param("recipientUserId") UUID recipientUserId,
            @Param("hasChannel") boolean hasChannel,
            @Param("channel") NotificationChannel channel,
            @Param("hasCategory") boolean hasCategory,
            @Param("category") NotificationCategory category,
            @Param("hasStatus") boolean hasStatus,
            @Param("status") DeliveryStatus status,
            Pageable pageable
    );

    @Query("""
            SELECT n.id FROM NotificationEntity n
            WHERE n.status IN :terminalStatuses
              AND n.createdAt < :cutoff
            ORDER BY n.createdAt ASC
            """)
    List<UUID> findTerminalIdsBefore(
            @Param("terminalStatuses") Collection<DeliveryStatus> terminalStatuses,
            @Param("cutoff") Instant cutoff,
            Pageable pageable
    );

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM NotificationEntity n WHERE n.id IN :ids")
    int deleteBatchByIds(@Param("ids") Collection<UUID> ids);
}
