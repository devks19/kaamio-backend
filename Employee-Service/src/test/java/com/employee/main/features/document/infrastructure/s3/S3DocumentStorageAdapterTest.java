package com.employee.main.features.document.infrastructure.s3;

import com.employee.main.features.document.application.port.out.DocumentStoragePort;
import com.employee.main.infrastructure.config.EmployeeProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedGetObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class S3DocumentStorageAdapterTest {

    private S3Client s3Client;
    private S3Presigner s3Presigner;
    private S3DocumentStorageAdapter adapter;

    @BeforeEach
    void setUp() {
        s3Client = mock(S3Client.class);
        s3Presigner = mock(S3Presigner.class);
        EmployeeProperties props = new EmployeeProperties();
        props.getStorage().setS3Enabled(true);
        props.getStorage().setBucket("kaamio-test-bucket");
        adapter = new S3DocumentStorageAdapter(
                s3Client,
                s3Presigner,
                props,
                Clock.fixed(Instant.parse("2026-12-09T10:00:00Z"), ZoneOffset.UTC)
        );
    }

    @Test
    void signsPresignedUrlsAndInspectsOrDeletesObjects() throws Exception {
        PresignedPutObjectRequest putRes = mock(PresignedPutObjectRequest.class);
        when(putRes.url()).thenReturn(URI.create("https://s3.example.com/upload").toURL());
        when(putRes.expiration()).thenReturn(Instant.parse("2026-12-09T10:10:00Z"));
        when(s3Presigner.presignPutObject(any(PutObjectPresignRequest.class))).thenReturn(putRes);

        DocumentStoragePort.PresignedUpload upload = adapter.generatePresignedUploadUrl(
                "employees/1/docs/contract.pdf", "application/pdf", 1234L, Duration.ofMinutes(10)
        );
        assertThat(upload.uploadUrl()).isEqualTo("https://s3.example.com/upload");
        assertThat(upload.requiredHeaders()).containsEntry("Content-Type", "application/pdf");

        PresignedGetObjectRequest getRes = mock(PresignedGetObjectRequest.class);
        when(getRes.url()).thenReturn(URI.create("https://s3.example.com/download").toURL());
        when(getRes.expiration()).thenReturn(Instant.parse("2026-12-09T10:05:00Z"));
        when(s3Presigner.presignGetObject(any(GetObjectPresignRequest.class))).thenReturn(getRes);

        DocumentStoragePort.PresignedDownload download = adapter.generatePresignedDownloadUrl(
                "employees/1/docs/contract.pdf", "contract.pdf", Duration.ofMinutes(5)
        );
        assertThat(download.downloadUrl()).isEqualTo("https://s3.example.com/download");

        when(s3Client.headObject(any(HeadObjectRequest.class)))
                .thenReturn(HeadObjectResponse.builder().contentLength(1234L).contentType("application/pdf").eTag("etag-1").build());

        DocumentStoragePort.StoredObjectMetadata meta = adapter.headObject("employees/1/docs/contract.pdf");
        assertThat(meta.exists()).isTrue();
        assertThat(meta.contentLengthBytes()).isEqualTo(1234L);

        adapter.deleteObjectQuietly("employees/1/docs/contract.pdf");
        verify(s3Client).deleteObject(any(DeleteObjectRequest.class));
    }

    @Test
    void returnsMissingMetadataOnNoSuchKey() {
        when(s3Client.headObject(any(HeadObjectRequest.class))).thenThrow(NoSuchKeyException.builder().message("missing").build());

        DocumentStoragePort.StoredObjectMetadata meta = adapter.headObject("missing/key");
        assertThat(meta.exists()).isFalse();
    }
}
