package com.employee.main.features.document.application.service;

import com.employee.main.features.document.application.port.out.DocumentStoragePort;
import com.employee.main.features.document.domain.enums.DocumentStatus;
import com.employee.main.features.document.infrastructure.persistence.entity.EmployeeDocumentEntity;
import com.employee.main.features.document.infrastructure.persistence.repository.JpaEmployeeDocumentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class DocumentCleanupScheduler {

    private static final int CLEANUP_BATCH_SIZE = 50;

    private final JpaEmployeeDocumentRepository documentRepository;
    private final DocumentStoragePort documentStoragePort;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    @Scheduled(fixedDelayString = "${app.employee.storage.cleanup-interval-ms:900000}")
    public int cleanupExpiredPendingUploads() {
        List<ExpiredCandidate> expired = transactionTemplate.execute(tx ->
                documentRepository.findExpiredPendingUploads(
                                DocumentStatus.PENDING_UPLOAD,
                                clock.instant(),
                                PageRequest.of(0, CLEANUP_BATCH_SIZE)
                        ).stream()
                        .map(doc -> new ExpiredCandidate(doc.getId(), doc.getObjectKey()))
                        .toList()
        );

        if (expired == null || expired.isEmpty()) {
            return 0;
        }

        List<UUID> deletedIds = new ArrayList<>(expired.size());
        for (ExpiredCandidate candidate : expired) {
            documentStoragePort.deleteObjectQuietly(candidate.objectKey());
            deletedIds.add(candidate.documentId());
        }

        transactionTemplate.executeWithoutResult(tx -> documentRepository.deleteAllByIdInBatch(deletedIds));
        log.info("Cleaned up {} expired pending document uploads", deletedIds.size());
        return deletedIds.size();
    }

    private record ExpiredCandidate(UUID documentId, String objectKey) {
    }
}
