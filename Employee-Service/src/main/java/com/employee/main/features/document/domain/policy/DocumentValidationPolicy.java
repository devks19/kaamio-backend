package com.employee.main.features.document.domain.policy;

import com.employee.main.features.document.domain.enums.DocumentCategory;
import com.employee.main.shared.exception.ErrorCode;
import com.employee.main.shared.exception.ValidationException;

import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Pure validation policy enforcing safe file names, allowed extension-to-MIME bindings,
 * and category-specific size limits so untrusted client MIME types alone are never trusted.
 */
public final class DocumentValidationPolicy {

    private static final Map<String, Set<String>> PHOTO_EXTENSION_MIMES = Map.of(
            "jpg", Set.of("image/jpeg"),
            "jpeg", Set.of("image/jpeg"),
            "png", Set.of("image/png"),
            "webp", Set.of("image/webp")
    );

    private static final Map<String, Set<String>> DOCUMENT_EXTENSION_MIMES = Map.of(
            "pdf", Set.of("application/pdf"),
            "jpg", Set.of("image/jpeg"),
            "jpeg", Set.of("image/jpeg"),
            "png", Set.of("image/png"),
            "docx", Set.of("application/vnd.openxmlformats-officedocument.wordprocessingml.document")
    );

    private DocumentValidationPolicy() {
    }

    public static String sanitizeFileName(String rawFileName) {
        if (rawFileName == null || rawFileName.isBlank()) {
            throw new ValidationException(ErrorCode.DOCUMENT_VALIDATION_ERROR, "File name is required");
        }
        String normalized = rawFileName.trim().replace('\\', '/');
        int lastSlash = normalized.lastIndexOf('/');
        String baseName = lastSlash >= 0 ? normalized.substring(lastSlash + 1) : normalized;
        baseName = baseName.replaceAll("[^A-Za-z0-9._-]", "_");
        if (baseName.isBlank() || baseName.startsWith(".") || baseName.contains("..")) {
            throw new ValidationException(ErrorCode.DOCUMENT_VALIDATION_ERROR, "File name contains disallowed path characters");
        }
        if (baseName.length() > 180) {
            throw new ValidationException(ErrorCode.DOCUMENT_VALIDATION_ERROR, "File name exceeds 180 characters");
        }
        return baseName;
    }

    public static void validateUploadRequest(
            DocumentCategory category,
            String sanitizedFileName,
            String declaredContentType,
            long declaredSizeBytes,
            long maxPhotoBytes,
            long maxDocumentBytes
    ) {
        if (category == null) {
            throw new ValidationException(ErrorCode.DOCUMENT_VALIDATION_ERROR, "Document category is required");
        }
        validateSize(category, declaredSizeBytes, maxPhotoBytes, maxDocumentBytes);
        validateExtensionAndMime(category, sanitizedFileName, declaredContentType);
    }

    public static void verifyStoredObjectMetadata(
            DocumentCategory category,
            String expectedFileName,
            String expectedContentType,
            long actualSizeBytes,
            String actualContentType,
            long maxPhotoBytes,
            long maxDocumentBytes
    ) {
        validateSize(category, actualSizeBytes, maxPhotoBytes, maxDocumentBytes);
        if (actualContentType == null || actualContentType.isBlank()) {
            throw new ValidationException(ErrorCode.DOCUMENT_VALIDATION_ERROR, "Stored object content type is missing");
        }
        String normalizedActualMime = normalizeMime(actualContentType);
        String normalizedExpectedMime = normalizeMime(expectedContentType);
        if (!normalizedActualMime.equals(normalizedExpectedMime)) {
            throw new ValidationException(
                    ErrorCode.DOCUMENT_VALIDATION_ERROR,
                    "Uploaded object content type does not match declared content type"
            );
        }
        validateExtensionAndMime(category, expectedFileName, normalizedActualMime);
    }

    private static void validateSize(
            DocumentCategory category,
            long sizeBytes,
            long maxPhotoBytes,
            long maxDocumentBytes
    ) {
        if (sizeBytes <= 0) {
            throw new ValidationException(ErrorCode.DOCUMENT_VALIDATION_ERROR, "File size must be greater than zero");
        }
        long limit = category == DocumentCategory.PROFILE_PHOTO ? maxPhotoBytes : maxDocumentBytes;
        if (sizeBytes > limit) {
            throw new ValidationException(
                    ErrorCode.DOCUMENT_VALIDATION_ERROR,
                    "File size exceeds maximum permitted limit of " + limit + " bytes for category " + category
            );
        }
    }

    private static void validateExtensionAndMime(
            DocumentCategory category,
            String sanitizedFileName,
            String rawContentType
    ) {
        if (rawContentType == null || rawContentType.isBlank()) {
            throw new ValidationException(ErrorCode.DOCUMENT_VALIDATION_ERROR, "Content type is required");
        }
        int dotIndex = sanitizedFileName.lastIndexOf('.');
        if (dotIndex <= 0 || dotIndex == sanitizedFileName.length() - 1) {
            throw new ValidationException(ErrorCode.DOCUMENT_VALIDATION_ERROR, "File must have a valid extension");
        }
        String ext = sanitizedFileName.substring(dotIndex + 1).toLowerCase(Locale.ROOT);
        String mime = normalizeMime(rawContentType);

        Map<String, Set<String>> allowedMap = category == DocumentCategory.PROFILE_PHOTO
                ? PHOTO_EXTENSION_MIMES
                : DOCUMENT_EXTENSION_MIMES;

        Set<String> allowedMimes = allowedMap.get(ext);
        if (allowedMimes == null) {
            throw new ValidationException(
                    ErrorCode.DOCUMENT_VALIDATION_ERROR,
                    "File extension '." + ext + "' is not permitted for category " + category
            );
        }
        if (!allowedMimes.contains(mime)) {
            throw new ValidationException(
                    ErrorCode.DOCUMENT_VALIDATION_ERROR,
                    "Content type '" + mime + "' does not match file extension '." + ext + "'"
            );
        }
    }

    private static String normalizeMime(String rawMime) {
        String lower = rawMime.trim().toLowerCase(Locale.ROOT);
        int semicolon = lower.indexOf(';');
        return semicolon >= 0 ? lower.substring(0, semicolon).trim() : lower;
    }
}
