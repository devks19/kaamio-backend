package com.employee.main.features.document.api.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.util.UUID;

@Schema(name = "ConfirmDocumentRequest", description = "Request payload to confirm and activate a document uploaded to AWS S3")
public record ConfirmDocumentRequest(
        @Schema(description = "Document UUID reserved via upload-url", example = "44444444-4444-4444-4444-444444444444", format = "uuid", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "documentId is required")
        UUID documentId,

        @Schema(description = "Optional previous document UUID replaced by this upload", nullable = true)
        UUID replaceDocumentId,

        @Schema(description = "Optional client-computed 64-char hex SHA-256 checksum", example = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", nullable = true)
        @Pattern(regexp = "^[A-Fa-f0-9]{64}$", message = "checksumSha256 must be a valid 64-character hex SHA-256 digest")
        String checksumSha256
) {
}
