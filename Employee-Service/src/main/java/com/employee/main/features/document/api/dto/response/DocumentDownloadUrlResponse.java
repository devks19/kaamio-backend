package com.employee.main.features.document.api.dto.response;

import com.employee.main.features.document.domain.enums.DocumentCategory;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.UUID;

@Schema(name = "DocumentDownloadUrlResponse", description = "Short-lived presigned AWS S3 GET URL for downloading an employee document")
public record DocumentDownloadUrlResponse(
        @Schema(description = "Document UUID", example = "44444444-4444-4444-4444-444444444444", format = "uuid")
        UUID documentId,
        @Schema(description = "Employee UUID", example = "33333333-3333-3333-3333-333333333333", format = "uuid")
        UUID employeeId,
        @Schema(description = "Document category", example = "IDENTITY_DOCUMENT")
        DocumentCategory category,
        @Schema(description = "Original file name", example = "national-id.pdf")
        String fileName,
        @Schema(description = "Validated MIME content type", example = "application/pdf")
        String contentType,
        @Schema(description = "File size in bytes", example = "245760")
        long fileSizeBytes,
        @Schema(description = "Presigned AWS S3 GET URL", format = "uri")
        String downloadUrl,
        @Schema(description = "UTC expiration timestamp for the presigned URL", example = "2026-12-09T10:15:00Z")
        Instant expiresAt
) {
}
