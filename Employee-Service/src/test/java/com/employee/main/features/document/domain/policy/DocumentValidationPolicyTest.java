package com.employee.main.features.document.domain.policy;

import com.employee.main.features.document.domain.enums.DocumentCategory;
import com.employee.main.shared.exception.ErrorCode;
import com.employee.main.shared.exception.ValidationException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DocumentValidationPolicyTest {

    private static final long MAX_PHOTO = 5 * 1024 * 1024L;
    private static final long MAX_DOC = 10 * 1024 * 1024L;

    @Test
    void sanitizesPathsAndValidatesMatchingExtensionsAndMimes() {
        String safe = DocumentValidationPolicy.sanitizeFileName("../nested/offer letter.pdf");
        assertThat(safe).isEqualTo("offer_letter.pdf");

        assertThatCode(() -> DocumentValidationPolicy.validateUploadRequest(
                DocumentCategory.EMPLOYMENT_DOCUMENT,
                safe,
                "application/pdf",
                2048,
                MAX_PHOTO,
                MAX_DOC
        )).doesNotThrowAnyException();

        assertThatCode(() -> DocumentValidationPolicy.verifyStoredObjectMetadata(
                DocumentCategory.EMPLOYMENT_DOCUMENT,
                safe,
                "application/pdf",
                2048,
                "application/pdf; charset=binary",
                MAX_PHOTO,
                MAX_DOC
        )).doesNotThrowAnyException();
    }

    @Test
    void rejectsSpoofedMimeTypesDisallowedExtensionsAndOversizedUploads() {
        assertThatThrownBy(() -> DocumentValidationPolicy.validateUploadRequest(
                DocumentCategory.IDENTITY_DOCUMENT,
                "malware.exe",
                "application/pdf",
                1024,
                MAX_PHOTO,
                MAX_DOC
        )).isInstanceOf(ValidationException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.DOCUMENT_VALIDATION_ERROR);

        assertThatThrownBy(() -> DocumentValidationPolicy.validateUploadRequest(
                DocumentCategory.PROFILE_PHOTO,
                "avatar.png",
                "image/jpeg",
                1024,
                MAX_PHOTO,
                MAX_DOC
        )).isInstanceOf(ValidationException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.DOCUMENT_VALIDATION_ERROR);

        assertThatThrownBy(() -> DocumentValidationPolicy.validateUploadRequest(
                DocumentCategory.PROFILE_PHOTO,
                "avatar.png",
                "image/png",
                MAX_PHOTO + 1,
                MAX_PHOTO,
                MAX_DOC
        )).isInstanceOf(ValidationException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.DOCUMENT_VALIDATION_ERROR);

        assertThatThrownBy(() -> DocumentValidationPolicy.verifyStoredObjectMetadata(
                DocumentCategory.IDENTITY_DOCUMENT,
                "passport.pdf",
                "application/pdf",
                1024,
                "text/html",
                MAX_PHOTO,
                MAX_DOC
        )).isInstanceOf(ValidationException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.DOCUMENT_VALIDATION_ERROR);
    }
}
