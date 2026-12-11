package com.employee.main.features.document.api.dto.response;

import com.employee.main.features.document.domain.enums.DocumentCategory;
import com.employee.main.features.document.domain.enums.DocumentStatus;
import com.employee.main.features.document.infrastructure.persistence.entity.EmployeeDocumentEntity;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.UUID;

@Schema(name = "EmployeeDocumentResponse", description = "Stored employee document metadata")
public record EmployeeDocumentResponse(
        @Schema(description = "Document UUID", format = "uuid")
        UUID documentId,
        @Schema(description = "Owning employee UUID", format = "uuid")
        UUID employeeId,
        @Schema(description = "Document category", example = "IDENTITY_DOCUMENT")
        DocumentCategory category,
        @Schema(description = "Upload lifecycle state", example = "ACTIVE")
        DocumentStatus status,
        @Schema(description = "Original sanitized file name", example = "national-id.pdf")
        String originalFileName,
        @Schema(description = "MIME content type", example = "application/pdf")
        String contentType,
        @Schema(description = "File size in bytes", example = "245760")
        long fileSizeBytes,
        @Schema(description = "SHA-256 hex checksum", nullable = true)
        String checksumSha256,
        @Schema(description = "Document verification flag", example = "false")
        boolean verified,
        @Schema(description = "Uploader user UUID", format = "uuid")
        UUID uploadedBy,
        @Schema(description = "UTC creation timestamp")
        Instant createdAt,
        @Schema(description = "UTC last update timestamp")
        Instant updatedAt
) {
    public static EmployeeDocumentResponse from(EmployeeDocumentEntity entity) {
        return new EmployeeDocumentResponse(
                entity.getId(),
                entity.getEmployeeId(),
                entity.getCategory(),
                entity.getStatus(),
                entity.getOriginalFileName(),
                entity.getContentType(),
                entity.getFileSizeBytes(),
                entity.getChecksumSha256(),
                entity.isVerified(),
                entity.getUploadedBy(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }
}
