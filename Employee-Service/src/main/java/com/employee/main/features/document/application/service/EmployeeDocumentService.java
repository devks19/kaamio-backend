package com.employee.main.features.document.application.service;

import com.employee.main.features.document.api.dto.request.ConfirmDocumentRequest;
import com.employee.main.features.document.api.dto.request.UploadUrlRequest;
import com.employee.main.features.document.api.dto.response.DocumentDownloadUrlResponse;
import com.employee.main.features.document.api.dto.response.EmployeeDocumentResponse;
import com.employee.main.features.document.api.dto.response.UploadUrlResponse;
import com.employee.main.features.document.application.port.out.DocumentStoragePort;
import com.employee.main.features.document.domain.enums.DocumentStatus;
import com.employee.main.features.document.domain.policy.DocumentValidationPolicy;
import com.employee.main.features.document.infrastructure.persistence.entity.EmployeeDocumentEntity;
import com.employee.main.features.document.infrastructure.persistence.repository.JpaEmployeeDocumentRepository;
import com.employee.main.features.employee.application.port.out.EmployeeOutboxPort;
import com.employee.main.features.employee.domain.enums.EmployeeHistoryAction;
import com.employee.main.features.employee.infrastructure.persistence.entity.EmploymentHistoryEntity;
import com.employee.main.features.employee.infrastructure.persistence.repository.JpaEmployeeRepository;
import com.employee.main.features.employee.infrastructure.persistence.repository.JpaEmploymentHistoryRepository;
import com.employee.main.infrastructure.config.EmployeeProperties;
import com.employee.main.infrastructure.security.SecurityAccessEvaluator;
import com.employee.main.shared.constants.MessagingConstants;
import com.employee.main.shared.constants.SecurityConstants;
import com.employee.main.shared.exception.ConflictException;
import com.employee.main.shared.exception.ErrorCode;
import com.employee.main.shared.exception.ForbiddenOperationException;
import com.employee.main.shared.exception.ResourceNotFoundException;
import com.employee.main.shared.exception.ValidationException;
import lombok.RequiredArgsConstructor;
import org.slf4j.MDC;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class EmployeeDocumentService {

    private final JpaEmployeeRepository employeeRepository;
    private final JpaEmployeeDocumentRepository documentRepository;
    private final JpaEmploymentHistoryRepository historyRepository;
    private final DocumentStoragePort documentStoragePort;
    private final EmployeeOutboxPort outboxPort;
    private final SecurityAccessEvaluator securityAccessEvaluator;
    private final EmployeeProperties employeeProperties;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    /**
     * Persists PENDING_UPLOAD metadata in a short DB transaction, then signs the presigned upload
     * URL outside the transaction. If presigning fails, cleans up the orphaned DB metadata row.
     */
    public UploadUrlResponse initiateUpload(UUID employeeId, UploadUrlRequest request, UUID actorUserId) {
        String sanitizedFileName = DocumentValidationPolicy.sanitizeFileName(request.fileName());
        String normalizedMime = request.contentType().trim().toLowerCase(Locale.ROOT);
        EmployeeProperties.Storage storageProps = employeeProperties.getStorage();

        DocumentValidationPolicy.validateUploadRequest(
                request.category(),
                sanitizedFileName,
                normalizedMime,
                request.fileSizeBytes(),
                storageProps.getMaxPhotoBytes(),
                storageProps.getMaxDocumentBytes()
        );

        UUID documentId = UUID.randomUUID();
        String objectKey = buildObjectKey(employeeId, documentId, sanitizedFileName);
        Instant uploadExpiresAt = clock.instant().plus(storageProps.getPresignedUploadTtl());

        transactionTemplate.executeWithoutResult(tx -> {
            if (!employeeRepository.existsById(employeeId)) {
                throw new ResourceNotFoundException(ErrorCode.EMPLOYEE_NOT_FOUND, "Employee not found");
            }
            EmployeeDocumentEntity entity = new EmployeeDocumentEntity();
            entity.setId(documentId);
            entity.setEmployeeId(employeeId);
            entity.setCategory(request.category());
            entity.setStatus(DocumentStatus.PENDING_UPLOAD);
            entity.setObjectKey(objectKey);
            entity.setOriginalFileName(sanitizedFileName);
            entity.setContentType(normalizedMime);
            entity.setFileSizeBytes(request.fileSizeBytes());
            entity.setUploadedBy(actorUserId != null ? actorUserId : employeeId);
            entity.setUploadExpiresAt(uploadExpiresAt);
            entity.setVerified(false);
            documentRepository.saveAndFlush(entity);
        });

        try {
            DocumentStoragePort.PresignedUpload presigned = documentStoragePort.generatePresignedUploadUrl(
                    objectKey,
                    normalizedMime,
                    request.fileSizeBytes(),
                    storageProps.getPresignedUploadTtl()
            );
            return new UploadUrlResponse(
                    documentId,
                    employeeId,
                    request.category(),
                    sanitizedFileName,
                    presigned.uploadUrl(),
                    presigned.expiresAt(),
                    presigned.requiredHeaders()
            );
        } catch (RuntimeException ex) {
            transactionTemplate.executeWithoutResult(tx -> documentRepository.deleteById(documentId));
            throw ex;
        }
    }

    /**
     * Verifies actual uploaded object metadata via S3 HeadObject OUTSIDE DB locks,
     * then commits ACTIVE status (and optional replacement) atomically inside a short transaction.
     */
    public EmployeeDocumentResponse confirmUpload(
            UUID employeeId,
            ConfirmDocumentRequest request,
            UUID actorUserId
    ) {
        PendingUploadMeta pending = transactionTemplate.execute(tx -> {
            EmployeeDocumentEntity doc = documentRepository.findByIdAndEmployeeId(request.documentId(), employeeId)
                    .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.DOCUMENT_NOT_FOUND, "Document not found"));
            if (doc.getStatus() != DocumentStatus.PENDING_UPLOAD) {
                throw new ConflictException(
                        ErrorCode.DOCUMENT_STATE_CONFLICT,
                        "Document upload has already been processed with status " + doc.getStatus()
                );
            }
            if (doc.getUploadExpiresAt() != null && clock.instant().isAfter(doc.getUploadExpiresAt())) {
                throw new ConflictException(
                        ErrorCode.DOCUMENT_STATE_CONFLICT,
                        "Presigned upload window has expired; initiate a new upload"
                );
            }
            return new PendingUploadMeta(
                    doc.getId(),
                    doc.getCategory(),
                    doc.getObjectKey(),
                    doc.getOriginalFileName(),
                    doc.getContentType()
            );
        });

        DocumentStoragePort.StoredObjectMetadata head = documentStoragePort.headObject(pending.objectKey());
        if (!head.exists()) {
            throw new ConflictException(
                    ErrorCode.DOCUMENT_STATE_CONFLICT,
                    "Uploaded document binary was not found in storage"
            );
        }

        EmployeeProperties.Storage storageProps = employeeProperties.getStorage();
        try {
            DocumentValidationPolicy.verifyStoredObjectMetadata(
                    pending.category(),
                    pending.originalFileName(),
                    pending.expectedContentType(),
                    head.contentLengthBytes(),
                    head.contentType(),
                    storageProps.getMaxPhotoBytes(),
                    storageProps.getMaxDocumentBytes()
            );
        } catch (ValidationException ex) {
            documentStoragePort.deleteObjectQuietly(pending.objectKey());
            transactionTemplate.executeWithoutResult(tx -> documentRepository.deleteById(pending.documentId()));
            throw ex;
        }

        return transactionTemplate.execute(tx -> {
            EmployeeDocumentEntity lockedDoc = documentRepository.findByIdAndEmployeeIdForUpdate(
                    request.documentId(), employeeId
            ).orElseThrow(() -> new ResourceNotFoundException(ErrorCode.DOCUMENT_NOT_FOUND, "Document not found"));

            if (lockedDoc.getStatus() != DocumentStatus.PENDING_UPLOAD) {
                throw new ConflictException(
                        ErrorCode.DOCUMENT_STATE_CONFLICT,
                        "Document upload has already been processed"
                );
            }

            boolean replaced = false;
            if (request.replaceDocumentId() != null) {
                if (request.replaceDocumentId().equals(lockedDoc.getId())) {
                    throw new ValidationException(ErrorCode.DOCUMENT_VALIDATION_ERROR, "Cannot replace document with itself");
                }
                EmployeeDocumentEntity previousDoc = documentRepository.findByIdAndEmployeeIdForUpdate(
                        request.replaceDocumentId(), employeeId
                ).orElseThrow(() -> new ResourceNotFoundException(
                        ErrorCode.DOCUMENT_NOT_FOUND,
                        "Document specified for replacement was not found"
                ));
                if (previousDoc.getStatus() != DocumentStatus.ACTIVE) {
                    throw new ConflictException(
                            ErrorCode.DOCUMENT_STATE_CONFLICT,
                            "Only ACTIVE documents can be replaced"
                    );
                }
                previousDoc.setStatus(DocumentStatus.REPLACED);
                documentRepository.save(previousDoc);
                replaced = true;
            }

            lockedDoc.setStatus(DocumentStatus.ACTIVE);
            lockedDoc.setVerified(true);
            lockedDoc.setFileSizeBytes(head.contentLengthBytes());
            lockedDoc.setChecksumSha256(request.checksumSha256());
            EmployeeDocumentEntity saved = documentRepository.saveAndFlush(lockedDoc);

            recordHistory(
                    employeeId,
                    replaced ? EmployeeHistoryAction.DOCUMENT_REPLACED : EmployeeHistoryAction.DOCUMENT_UPLOADED,
                    replaced ? request.replaceDocumentId().toString() : null,
                    saved.getCategory().name() + ":" + saved.getOriginalFileName(),
                    replaced ? "Employee document replaced" : "Employee document uploaded",
                    actorUserId
            );

            outboxPort.enqueueEvent(
                    employeeId,
                    MessagingConstants.EVENT_EMPLOYEE_UPDATED,
                    MessagingConstants.ROUTING_EMPLOYEE_UPDATED,
                    MDC.get(SecurityConstants.MDC_TRACE_ID),
                    Map.of(
                            "employeeId", employeeId,
                            "documentId", saved.getId(),
                            "documentCategory", saved.getCategory().name(),
                            "action", replaced ? "DOCUMENT_REPLACED" : "DOCUMENT_UPLOADED",
                            "occurredAt", clock.instant().toString()
                    )
            );

            return EmployeeDocumentResponse.from(saved);
        });
    }

    public List<EmployeeDocumentResponse> listDocuments(UUID employeeId, Authentication authentication) {
        List<EmployeeDocumentEntity> docs = transactionTemplate.execute(tx -> {
            if (!employeeRepository.existsById(employeeId)) {
                throw new ResourceNotFoundException(ErrorCode.EMPLOYEE_NOT_FOUND, "Employee not found");
            }
            return documentRepository.findByEmployeeIdAndStatusInOrderByCreatedAtDesc(
                    employeeId,
                    List.of(DocumentStatus.ACTIVE)
            );
        });

        if (docs == null) {
            return List.of();
        }
        return docs.stream()
                .filter(doc -> securityAccessEvaluator.canAccessDocument(
                        authentication,
                        employeeId,
                        doc.getCategory().isSensitive(),
                        SecurityConstants.PERMISSION_DOCUMENT_READ,
                        SecurityConstants.PERMISSION_DOCUMENT_SENSITIVE_READ
                ))
                .map(EmployeeDocumentResponse::from)
                .toList();
    }

    public DocumentDownloadUrlResponse generateDownloadUrl(
            UUID employeeId,
            UUID documentId,
            Authentication authentication
    ) {
        EmployeeDocumentEntity doc = transactionTemplate.execute(tx ->
                documentRepository.findByIdAndEmployeeId(documentId, employeeId)
                        .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.DOCUMENT_NOT_FOUND, "Document not found"))
        );

        boolean allowed = securityAccessEvaluator.canAccessDocument(
                authentication,
                employeeId,
                doc.getCategory().isSensitive(),
                SecurityConstants.PERMISSION_DOCUMENT_READ,
                SecurityConstants.PERMISSION_DOCUMENT_SENSITIVE_READ
        );
        if (!allowed) {
            throw new ForbiddenOperationException(
                    ErrorCode.FORBIDDEN,
                    "You do not have permission to access this employee document"
            );
        }

        if (doc.getStatus() != DocumentStatus.ACTIVE) {
            throw new ConflictException(
                    ErrorCode.DOCUMENT_STATE_CONFLICT,
                    "Document is not available for download (status: " + doc.getStatus() + ")"
            );
        }

        DocumentStoragePort.PresignedDownload presigned = documentStoragePort.generatePresignedDownloadUrl(
                doc.getObjectKey(),
                doc.getOriginalFileName(),
                employeeProperties.getStorage().getPresignedDownloadTtl()
        );

        return new DocumentDownloadUrlResponse(
                doc.getId(),
                doc.getEmployeeId(),
                doc.getCategory(),
                doc.getOriginalFileName(),
                doc.getContentType(),
                doc.getFileSizeBytes(),
                presigned.downloadUrl(),
                presigned.expiresAt()
        );
    }

    public void deleteDocument(UUID employeeId, UUID documentId, UUID actorUserId) {
        String objectKey = transactionTemplate.execute(tx -> {
            EmployeeDocumentEntity lockedDoc = documentRepository.findByIdAndEmployeeIdForUpdate(documentId, employeeId)
                    .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.DOCUMENT_NOT_FOUND, "Document not found"));
            if (lockedDoc.getStatus() == DocumentStatus.DELETED) {
                return null;
            }
            String key = lockedDoc.getObjectKey();
            lockedDoc.setStatus(DocumentStatus.DELETED);
            documentRepository.saveAndFlush(lockedDoc);

            recordHistory(
                    employeeId,
                    EmployeeHistoryAction.DOCUMENT_DELETED,
                    lockedDoc.getCategory().name() + ":" + lockedDoc.getOriginalFileName(),
                    null,
                    "Employee document deleted",
                    actorUserId
            );
            return key;
        });

        if (objectKey != null) {
            documentStoragePort.deleteObjectQuietly(objectKey);
        }
    }

    private String buildObjectKey(UUID employeeId, UUID documentId, String sanitizedFileName) {
        return "employees/" + employeeId + "/documents/" + documentId + "/" + sanitizedFileName;
    }

    private void recordHistory(
            UUID employeeId,
            EmployeeHistoryAction action,
            String previousValue,
            String newValue,
            String reason,
            UUID changedBy
    ) {
        EmploymentHistoryEntity history = new EmploymentHistoryEntity();
        history.setId(UUID.randomUUID());
        history.setEmployeeId(employeeId);
        history.setAction(action);
        history.setPreviousValue(previousValue);
        history.setNewValue(newValue);
        history.setReason(reason);
        history.setChangedBy(changedBy);
        history.setChangedAt(clock.instant());
        historyRepository.save(history);
    }

    private record PendingUploadMeta(
            UUID documentId,
            com.employee.main.features.document.domain.enums.DocumentCategory category,
            String objectKey,
            String originalFileName,
            String expectedContentType
    ) {
    }
}
