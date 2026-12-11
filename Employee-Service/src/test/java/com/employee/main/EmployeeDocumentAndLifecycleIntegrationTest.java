package com.employee.main;

import com.employee.main.features.document.application.port.out.DocumentStoragePort;
import com.employee.main.features.document.application.service.DocumentCleanupScheduler;
import com.employee.main.features.document.domain.enums.DocumentCategory;
import com.employee.main.features.document.domain.enums.DocumentStatus;
import com.employee.main.features.document.infrastructure.persistence.entity.EmployeeDocumentEntity;
import com.employee.main.features.document.infrastructure.persistence.repository.JpaEmployeeDocumentRepository;
import com.employee.main.features.document.infrastructure.s3.LocalDevDocumentStorageAdapter;
import com.employee.main.features.employee.application.service.EmployeeService;
import com.employee.main.features.employee.domain.enums.AccountLifecycleState;
import com.employee.main.features.employee.domain.enums.EmploymentStatus;
import com.employee.main.features.employee.domain.enums.EmploymentType;
import com.employee.main.features.employee.infrastructure.persistence.entity.EmployeeEntity;
import com.employee.main.features.employee.infrastructure.persistence.repository.JpaEmployeeRepository;
import com.employee.main.features.lifecycle.application.service.EmployeeLifecycleEventHandlerService;
import com.employee.main.features.lifecycle.infrastructure.persistence.repository.OutboxEventRepository;
import com.employee.main.infrastructure.cache.TwoLevelCacheService;
import com.employee.main.infrastructure.security.AuthzSnapshotService;
import com.employee.main.shared.constants.CacheConstants;
import com.employee.main.shared.constants.MessagingConstants;
import com.employee.main.shared.constants.SecurityConstants;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
class EmployeeDocumentAndLifecycleIntegrationTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private LocalDevDocumentStorageAdapter localStorageAdapter;

    @Autowired
    private JpaEmployeeDocumentRepository documentRepository;

    @Autowired
    private JpaEmployeeRepository employeeRepository;

    @Autowired
    private DocumentCleanupScheduler cleanupScheduler;

    @Autowired
    private TwoLevelCacheService cacheService;

    @Autowired
    private EmployeeService employeeService;

    @Autowired
    private EmployeeLifecycleEventHandlerService lifecycleEventHandler;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Value("${app.auth.jwt.secret}")
    private String jwtSecret;

    @Value("${app.auth.jwt.issuer}")
    private String jwtIssuer;

    private MockMvc mockMvc;

    @BeforeEach
    void setUpMockMvc() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(SecurityMockMvcConfigurers.springSecurity())
                .build();
    }

    @Test
    void enforcesDocumentValidationReplacementSensitiveAccessAndCleanup() throws Exception {
        String adminToken = createToken(UUID.randomUUID(), List.of("ROLE_ADMIN"));
        UUID ownerAuthId = UUID.randomUUID();
        String ownerToken = createToken(ownerAuthId, List.of("ROLE_USER"));
        UUID outsiderAuthId = UUID.randomUUID();
        String outsiderToken = createToken(outsiderAuthId, List.of("ROLE_USER"));

        // Non-sensitive HR viewer has employee:document:read WITHOUT sensitive:read
        UUID hrViewerAuthId = UUID.randomUUID();
        cacheService.put(
                CacheConstants.AUTHZ_PREFIX + hrViewerAuthId,
                new AuthzSnapshotService.AuthzSnapshot(
                        true,
                        Set.of("ROLE_HR"),
                        Set.of(SecurityConstants.PERMISSION_DOCUMENT_READ)
                ),
                Duration.ofMinutes(5),
                0
        );
        String hrViewerToken = createToken(hrViewerAuthId, List.of("ROLE_HR"));

        UUID employeeId = createEmployee(adminToken, ownerAuthId);

        // Reject executable/spoofed uploads & oversized files
        mockMvc.perform(post("/api/v1/employees/" + employeeId + "/documents/upload-url")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"category":"IDENTITY_DOCUMENT","fileName":"script.exe","contentType":"application/pdf","fileSizeBytes":1024}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.metadata.errorCode").value("DOCUMENT_VALIDATION_ERROR"));

        mockMvc.perform(post("/api/v1/employees/" + employeeId + "/documents/upload-url")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"category":"PROFILE_PHOTO","fileName":"avatar.png","contentType":"image/png","fileSizeBytes":99999999}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.metadata.errorCode").value("DOCUMENT_VALIDATION_ERROR"));

        // 1. Upload & confirm sensitive IDENTITY_DOCUMENT + replace it
        UUID idDoc1 = uploadAndConfirmDoc(ownerToken, employeeId, DocumentCategory.IDENTITY_DOCUMENT,
                "passport-v1.pdf", "application/pdf", 2048L, null);
        UUID idDoc2 = uploadAndConfirmDoc(ownerToken, employeeId, DocumentCategory.IDENTITY_DOCUMENT,
                "passport-v2.pdf", "application/pdf", 4096L, idDoc1);

        assertThat(documentRepository.findById(idDoc1).orElseThrow().getStatus()).isEqualTo(DocumentStatus.REPLACED);

        // 2. Upload non-sensitive EDUCATIONAL_CERTIFICATE
        UUID certDoc = uploadAndConfirmDoc(ownerToken, employeeId, DocumentCategory.EDUCATIONAL_CERTIFICATE,
                "degree.pdf", "application/pdf", 3072L, null);

        // Outsider employee gets 403 on list & download
        mockMvc.perform(get("/api/v1/employees/" + employeeId + "/documents")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + outsiderToken))
                .andExpect(status().isForbidden());

        // HR viewer without sensitive permission sees ONLY degree.pdf in list, gets 200 downloading cert, and 403 on passport-v2
        MvcResult hrListRes = mockMvc.perform(get("/api/v1/employees/" + employeeId + "/documents")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + hrViewerToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode hrDocs = objectMapper.readTree(hrListRes.getResponse().getContentAsString()).get("data");
        assertThat(hrDocs).hasSize(1);
        assertThat(hrDocs.get(0).get("documentId").asString()).isEqualTo(certDoc.toString());

        mockMvc.perform(get("/api/v1/employees/" + employeeId + "/documents/" + certDoc + "/download-url")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + hrViewerToken))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/employees/" + employeeId + "/documents/" + idDoc2 + "/download-url")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + hrViewerToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.metadata.errorCode").value("EMPLOYEE_FORBIDDEN"));

        // Owner & Admin can download sensitive IDENTITY_DOCUMENT via presigned URL
        mockMvc.perform(get("/api/v1/employees/" + employeeId + "/documents/" + idDoc2 + "/download-url")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.downloadUrl").isNotEmpty());

        // Stored object tampering detection during confirmation
        MvcResult initSpoofed = mockMvc.perform(post("/api/v1/employees/" + employeeId + "/documents/upload-url")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"category":"OTHER","fileName":"notes.pdf","contentType":"application/pdf","fileSizeBytes":1024}
                                """))
                .andExpect(status().isCreated())
                .andReturn();
        UUID spoofDocId = UUID.fromString(objectMapper.readTree(initSpoofed.getResponse().getContentAsString())
                .at("/data/documentId").asString());
        EmployeeDocumentEntity spoofEntity = documentRepository.findById(spoofDocId).orElseThrow();
        localStorageAdapter.overrideObjectMetadata(
                spoofEntity.getObjectKey(),
                new DocumentStoragePort.StoredObjectMetadata(true, 1024L, "text/html", "etag")
        );

        mockMvc.perform(post("/api/v1/employees/" + employeeId + "/documents")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"documentId\":\"" + spoofDocId + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.metadata.errorCode").value("DOCUMENT_VALIDATION_ERROR"));
        assertThat(documentRepository.findById(spoofDocId)).isEmpty();

        // Delete active document
        mockMvc.perform(delete("/api/v1/employees/" + employeeId + "/documents/" + certDoc)
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/employees/" + employeeId + "/documents/" + certDoc + "/download-url")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.metadata.errorCode").value("DOCUMENT_STATE_CONFLICT"));

        // Expired pending upload cleanup removes orphaned metadata + storage key
        MvcResult pendingRes = mockMvc.perform(post("/api/v1/employees/" + employeeId + "/documents/upload-url")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"category":"OTHER","fileName":"abandoned.pdf","contentType":"application/pdf","fileSizeBytes":512}
                                """))
                .andExpect(status().isCreated())
                .andReturn();
        UUID pendingId = UUID.fromString(objectMapper.readTree(pendingRes.getResponse().getContentAsString())
                .at("/data/documentId").asString());
        EmployeeDocumentEntity pendingEntity = documentRepository.findById(pendingId).orElseThrow();
        pendingEntity.setUploadExpiresAt(Instant.now().minusSeconds(60));
        documentRepository.saveAndFlush(pendingEntity);

        int cleaned = cleanupScheduler.cleanupExpiredPendingUploads();
        assertThat(cleaned).isGreaterThanOrEqualTo(1);
        assertThat(documentRepository.findById(pendingId)).isEmpty();
        assertThat(localStorageAdapter.headObject(pendingEntity.getObjectKey()).exists()).isFalse();
    }

    @Test
    void processesAuthAndUserLifecycleEventsIdempotentlyAndHandlesOutOfOrderDelivery() throws Exception {
        String adminToken = createToken(UUID.randomUUID(), List.of("ROLE_ADMIN"));
        UUID authUserId = UUID.randomUUID();
        UUID employeeId = createEmployee(adminToken, authUserId);

        // Warm employee summary & authz caches
        employeeService.getEmployeeSummary(employeeId);
        cacheService.put(
                CacheConstants.AUTHZ_PREFIX + authUserId,
                new AuthzSnapshotService.AuthzSnapshot(true, Set.of("ROLE_USER"), Set.of("employee:read")),
                Duration.ofMinutes(5),
                0
        );

        Instant t2 = Instant.parse("2026-12-09T10:05:00Z");
        Instant t1Earlier = Instant.parse("2026-12-09T10:01:00Z");

        String suspendEventId = "evt-" + UUID.randomUUID();
        boolean firstHandled = lifecycleEventHandler.processEvent(
                suspendEventId,
                MessagingConstants.EVENT_ACCOUNT_STATUS_CHANGED,
                1,
                "trace-lifecycle-1",
                t2,
                """
                        {"userId":"%s","previousStatus":"ACTIVE","newStatus":"SUSPENDED","reason":"Security hold","occurredAt":"%s"}
                        """.formatted(authUserId, t2)
        );
        assertThat(firstHandled).isTrue();

        // Auth account status updated while HR employmentStatus remains untouched
        EmployeeEntity afterSuspend = employeeRepository.findById(employeeId).orElseThrow();
        assertThat(afterSuspend.getAccountStatus()).isEqualTo(AccountLifecycleState.SUSPENDED);
        assertThat(afterSuspend.getEmploymentStatus()).isEqualTo(EmploymentStatus.ACTIVE);
        assertThat(cacheService.getIfPresent(CacheConstants.AUTHZ_PREFIX + authUserId, AuthzSnapshotService.AuthzSnapshot.class)).isNull();

        // Duplicate delivery ignored idempotently
        boolean duplicateHandled = lifecycleEventHandler.processEvent(
                suspendEventId,
                MessagingConstants.EVENT_ACCOUNT_STATUS_CHANGED,
                1,
                "trace-lifecycle-1",
                t2,
                """
                        {"userId":"%s","previousStatus":"ACTIVE","newStatus":"SUSPENDED","occurredAt":"%s"}
                        """.formatted(authUserId, t2)
        );
        assertThat(duplicateHandled).isFalse();

        // Older out-of-order ACTIVE event must NOT overwrite newer SUSPENDED status
        lifecycleEventHandler.processEvent(
                "evt-" + UUID.randomUUID(),
                MessagingConstants.EVENT_ACCOUNT_STATUS_CHANGED,
                1,
                "trace-lifecycle-2",
                t1Earlier,
                """
                        {"userId":"%s","previousStatus":"PENDING_VERIFICATION","newStatus":"ACTIVE","occurredAt":"%s"}
                        """.formatted(authUserId, t1Earlier)
        );
        EmployeeEntity afterOutOfOrder = employeeRepository.findById(employeeId).orElseThrow();
        assertThat(afterOutOfOrder.getAccountStatus()).isEqualTo(AccountLifecycleState.SUSPENDED);

        // UserProfileUpdated syncs userProfileId & evicts summary cache
        lifecycleEventHandler.processEvent(
                "evt-" + UUID.randomUUID(),
                MessagingConstants.EVENT_USER_PROFILE_UPDATED,
                1,
                "trace-lifecycle-3",
                t2.plusSeconds(10),
                """
                        {"userId":"%s","displayName":"Updated Name","profileCompleted":true}
                        """.formatted(authUserId)
        );
        assertThat(employeeRepository.findById(employeeId).orElseThrow().getUserProfileId()).isEqualTo(authUserId);

        // AccountDeleted marks DELETED and emits EmployeeDeleted outbox event
        lifecycleEventHandler.processEvent(
                "evt-" + UUID.randomUUID(),
                MessagingConstants.EVENT_ACCOUNT_DELETED,
                1,
                "trace-lifecycle-4",
                t2.plusSeconds(30),
                """
                        {"userId":"%s","occurredAt":"%s"}
                        """.formatted(authUserId, t2.plusSeconds(30))
        );
        assertThat(employeeRepository.findById(employeeId).orElseThrow().getAccountStatus())
                .isEqualTo(AccountLifecycleState.DELETED);
        assertThat(outboxEventRepository.findAll())
                .anyMatch(evt -> employeeId.equals(evt.getAggregateId())
                        && MessagingConstants.EVENT_EMPLOYEE_DELETED.equals(evt.getEventType()));
    }

    private UUID uploadAndConfirmDoc(
            String token,
            UUID employeeId,
            DocumentCategory category,
            String fileName,
            String contentType,
            long sizeBytes,
            UUID replaceDocumentId
    ) throws Exception {
        MvcResult init = mockMvc.perform(post("/api/v1/employees/" + employeeId + "/documents/upload-url")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"category":"%s","fileName":"%s","contentType":"%s","fileSizeBytes":%d}
                                """.formatted(category, fileName, contentType, sizeBytes)))
                .andExpect(status().isCreated())
                .andReturn();

        UUID docId = UUID.fromString(objectMapper.readTree(init.getResponse().getContentAsString())
                .at("/data/documentId").asString());

        String confirmBody = replaceDocumentId == null
                ? "{\"documentId\":\"%s\"}".formatted(docId)
                : "{\"documentId\":\"%s\",\"replaceDocumentId\":\"%s\"}".formatted(docId, replaceDocumentId);

        mockMvc.perform(post("/api/v1/employees/" + employeeId + "/documents")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(confirmBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));

        return docId;
    }

    private UUID createEmployee(String adminToken, UUID authUserId) throws Exception {
        String sfx = UUID.randomUUID().toString().substring(0, 8);
        MvcResult res = mockMvc.perform(post("/api/v1/employees")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "authUserId":"%s",
                                  "workEmail":"doc-%s@kaamio.test",
                                  "fullName":"Document Owner %s",
                                  "employmentType":"%s",
                                  "employmentStatus":"%s",
                                  "joiningDate":"2026-12-01"
                                }
                                """.formatted(authUserId, sfx, sfx, EmploymentType.FULL_TIME, EmploymentStatus.ACTIVE)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString())
                .at("/data/employeeId").asString());
    }

    private String createToken(UUID userId, List<String> roles) throws Exception {
        Instant now = Instant.now();
        JWTClaimsSet claimsSet = new JWTClaimsSet.Builder()
                .subject(userId.toString())
                .issuer(jwtIssuer)
                .jwtID(UUID.randomUUID().toString())
                .issueTime(Date.from(now))
                .claim("iatMs", now.toEpochMilli())
                .claim("email", "user@kaamio.test")
                .claim("roles", roles)
                .expirationTime(Date.from(now.plusSeconds(600)))
                .build();

        SignedJWT signed = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claimsSet);
        signed.sign(new MACSigner(jwtSecret.getBytes(StandardCharsets.UTF_8)));
        return signed.serialize();
    }
}
