package com.employee.main.features.document.infrastructure.s3;

import com.employee.main.features.document.application.port.out.DocumentStoragePort;
import com.employee.main.infrastructure.config.EmployeeProperties;
import com.employee.main.shared.exception.ErrorCode;
import com.employee.main.shared.exception.ExternalServiceException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedGetObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;

@Slf4j
@Component
@ConditionalOnProperty(name = "app.employee.storage.s3-enabled", havingValue = "true")
@RequiredArgsConstructor
public class S3DocumentStorageAdapter implements DocumentStoragePort {

    private final S3Client s3Client;
    private final S3Presigner s3Presigner;
    private final EmployeeProperties employeeProperties;
    private final Clock clock;

    @Override
    public PresignedUpload generatePresignedUploadUrl(
            String objectKey,
            String contentType,
            long contentLengthBytes,
            Duration ttl
    ) {
        try {
            PutObjectRequest putRequest = PutObjectRequest.builder()
                    .bucket(bucket())
                    .key(objectKey)
                    .contentType(contentType)
                    .contentLength(contentLengthBytes)
                    .build();

            PutObjectPresignRequest presignRequest = PutObjectPresignRequest.builder()
                    .signatureDuration(ttl)
                    .putObjectRequest(putRequest)
                    .build();

            PresignedPutObjectRequest presigned = s3Presigner.presignPutObject(presignRequest);
            Instant expiresAt = presigned.expiration() != null
                    ? presigned.expiration()
                    : clock.instant().plus(ttl);

            return new PresignedUpload(
                    presigned.url().toString(),
                    expiresAt,
                    Map.of("Content-Type", contentType)
            );
        } catch (SdkException ex) {
            throw new ExternalServiceException(
                    ErrorCode.STORAGE_UNAVAILABLE,
                    "Unable to generate S3 presigned upload URL",
                    ex
            );
        }
    }

    @Override
    public PresignedDownload generatePresignedDownloadUrl(
            String objectKey,
            String downloadFileName,
            Duration ttl
    ) {
        try {
            GetObjectRequest getRequest = GetObjectRequest.builder()
                    .bucket(bucket())
                    .key(objectKey)
                    .responseContentDisposition("attachment; filename=\"" + downloadFileName + "\"")
                    .build();

            GetObjectPresignRequest presignRequest = GetObjectPresignRequest.builder()
                    .signatureDuration(ttl)
                    .getObjectRequest(getRequest)
                    .build();

            PresignedGetObjectRequest presigned = s3Presigner.presignGetObject(presignRequest);
            Instant expiresAt = presigned.expiration() != null
                    ? presigned.expiration()
                    : clock.instant().plus(ttl);

            return new PresignedDownload(presigned.url().toString(), expiresAt);
        } catch (SdkException ex) {
            throw new ExternalServiceException(
                    ErrorCode.STORAGE_UNAVAILABLE,
                    "Unable to generate S3 presigned download URL",
                    ex
            );
        }
    }

    @Override
    public StoredObjectMetadata headObject(String objectKey) {
        try {
            HeadObjectResponse head = s3Client.headObject(HeadObjectRequest.builder()
                    .bucket(bucket())
                    .key(objectKey)
                    .build());
            return new StoredObjectMetadata(
                    true,
                    head.contentLength() != null ? head.contentLength() : 0L,
                    head.contentType(),
                    head.eTag()
            );
        } catch (NoSuchKeyException ex) {
            return new StoredObjectMetadata(false, 0L, null, null);
        } catch (SdkException ex) {
            if (ex instanceof software.amazon.awssdk.services.s3.model.S3Exception s3Ex && s3Ex.statusCode() == 404) {
                return new StoredObjectMetadata(false, 0L, null, null);
            }
            throw new ExternalServiceException(
                    ErrorCode.STORAGE_UNAVAILABLE,
                    "Unable to inspect document metadata in S3",
                    ex
            );
        }
    }

    @Override
    public void deleteObjectQuietly(String objectKey) {
        try {
            s3Client.deleteObject(DeleteObjectRequest.builder()
                    .bucket(bucket())
                    .key(objectKey)
                    .build());
        } catch (SdkException ex) {
            log.warn("Failed to delete S3 object {}: {}", objectKey, ex.getMessage());
        }
    }

    private String bucket() {
        return employeeProperties.getStorage().getBucket();
    }
}
