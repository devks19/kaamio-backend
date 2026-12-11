package com.employee.main.features.document.api.dto.request;

import com.employee.main.features.document.domain.enums.DocumentCategory;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

@Schema(name = "UploadUrlRequest", description = "Request payload to obtain an AWS S3 presigned PUT URL for an employee document")
public record UploadUrlRequest(
        @Schema(description = "Document classification category", example = "IDENTITY_DOCUMENT", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "Document category is required")
        DocumentCategory category,

        @Schema(description = "Original file name with permitted extension", example = "national-id.pdf", maxLength = 255, requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "File name is required")
        @Size(max = 255, message = "File name must not exceed 255 characters")
        String fileName,

        @Schema(description = "Expected MIME type matching server-side policy", example = "application/pdf", maxLength = 128, requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "Content type is required")
        @Size(max = 128, message = "Content type must not exceed 128 characters")
        String contentType,

        @Schema(description = "Exact file size in bytes", example = "245760", minimum = "1", requiredMode = Schema.RequiredMode.REQUIRED)
        @Positive(message = "File size must be positive")
        long fileSizeBytes
) {
}
