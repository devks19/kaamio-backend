package com.employee.main.features.document.application.port.out;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

public interface DocumentStoragePort {

    PresignedUpload generatePresignedUploadUrl(
            String objectKey,
            String contentType,
            long contentLengthBytes,
            Duration ttl
    );

    PresignedDownload generatePresignedDownloadUrl(
            String objectKey,
            String downloadFileName,
            Duration ttl
    );

    StoredObjectMetadata headObject(String objectKey);

    void deleteObjectQuietly(String objectKey);

    record PresignedUpload(
            String uploadUrl,
            Instant expiresAt,
            Map<String, String> requiredHeaders
    ) {
    }

    record PresignedDownload(
            String downloadUrl,
            Instant expiresAt
    ) {
    }

    record StoredObjectMetadata(
            boolean exists,
            long contentLengthBytes,
            String contentType,
            String eTag
    ) {
    }
}
