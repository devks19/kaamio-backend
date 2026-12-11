package com.employee.main.features.document.infrastructure.s3;

import com.employee.main.features.document.application.port.out.DocumentStoragePort;
import com.employee.main.infrastructure.config.EmployeeProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Safe development/test adapter used when AWS S3 integration is disabled (s3-enabled=false).
 * Tracks simulated uploaded object keys in memory so presigned upload, HEAD verification,
 * download URL signing, and cleanup workflows execute identically without AWS credentials.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "app.employee.storage.s3-enabled", havingValue = "false", matchIfMissing = true)
@RequiredArgsConstructor
public class LocalDevDocumentStorageAdapter implements DocumentStoragePort {

    private final EmployeeProperties employeeProperties;
    private final Clock clock;
    private final ConcurrentHashMap<String, StoredObjectMetadata> objects = new ConcurrentHashMap<>();

    @Override
    public PresignedUpload generatePresignedUploadUrl(
            String objectKey,
            String contentType,
            long contentLengthBytes,
            Duration ttl
    ) {
        Instant expiresAt = clock.instant().plus(ttl);
        objects.put(objectKey, new StoredObjectMetadata(true, contentLengthBytes, contentType, UUID.randomUUID().toString()));
        String url = "https://local-s3-stub.kaamio.invalid/"
                + urlEncode(employeeProperties.getStorage().getBucket())
                + "/" + objectKey
                + "?X-Expires=" + expiresAt.getEpochSecond();
        return new PresignedUpload(url, expiresAt, Map.of("Content-Type", contentType));
    }

    @Override
    public PresignedDownload generatePresignedDownloadUrl(
            String objectKey,
            String downloadFileName,
            Duration ttl
    ) {
        Instant expiresAt = clock.instant().plus(ttl);
        String url = "https://local-s3-stub.kaamio.invalid/"
                + urlEncode(employeeProperties.getStorage().getBucket())
                + "/" + objectKey
                + "?response-content-disposition=" + urlEncode("attachment; filename=\"" + downloadFileName + "\"")
                + "&X-Expires=" + expiresAt.getEpochSecond();
        return new PresignedDownload(url, expiresAt);
    }

    @Override
    public StoredObjectMetadata headObject(String objectKey) {
        return objects.getOrDefault(objectKey, new StoredObjectMetadata(false, 0L, null, null));
    }

    @Override
    public void deleteObjectQuietly(String objectKey) {
        objects.remove(objectKey);
    }

    public void overrideObjectMetadata(String objectKey, StoredObjectMetadata metadata) {
        if (metadata == null || !metadata.exists()) {
            objects.remove(objectKey);
        } else {
            objects.put(objectKey, metadata);
        }
    }

    private String urlEncode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
