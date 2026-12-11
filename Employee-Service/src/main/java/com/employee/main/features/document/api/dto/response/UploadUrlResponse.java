package com.employee.main.features.document.api.dto.response;

import com.employee.main.features.document.domain.enums.DocumentCategory;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Schema(name = "UploadUrlResponse", description = "Presigned AWS S3 PUT upload instructions")
public record UploadUrlResponse(
        @Schema(description = "Reserved document UUID to supply upon confirmation", format = "uuid")
        UUID documentId,
        @Schema(description = "Employee UUID", format = "uuid")
        UUID employeeId,
        @Schema(description = "Document category", example = "IDENTITY_DOCUMENT")
        DocumentCategory category,
        @Schema(description = "Sanitized object file name", example = "national-id.pdf")
        String fileName,
        @Schema(description = "Short-lived AWS S3 presigned PUT URL (call S3 directly, not through Gateway)", format = "uri")
        String uploadUrl,
        @Schema(description = "UTC expiration timestamp for the presigned upload URL")
        Instant expiresAt,
        @Schema(description = "Signed HTTP headers that must accompany the S3 PUT request")
        Map<String, String> requiredHeaders
) {
}
