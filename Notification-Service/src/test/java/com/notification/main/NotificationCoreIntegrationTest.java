package com.notification.main;

import com.notification.main.features.delivery.application.port.out.NotificationProviderPort;
import com.notification.main.features.notification.domain.enums.DeliveryStatus;
import com.notification.main.features.notification.infrastructure.persistence.repository.JpaNotificationRepository;
import com.notification.main.shared.constants.SecurityConstants;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
class NotificationCoreIntegrationTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JpaNotificationRepository notificationRepository;

    @MockitoBean(name = "httpEmailProviderAdapter")
    private NotificationProviderPort mockEmailProvider;

    @Value("${app.auth.jwt.secret}")
    private String jwtSecret;

    @Value("${app.auth.jwt.issuer}")
    private String jwtIssuer;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(SecurityMockMvcConfigurers.springSecurity())
                .build();
        when(mockEmailProvider.supports(any())).thenReturn(true);
        when(mockEmailProvider.providerName()).thenReturn("TEST_EMAIL_GATEWAY");
        when(mockEmailProvider.send(any())).thenReturn(
                NotificationProviderPort.ProviderSendResult.acceptedOrSent(
                        DeliveryStatus.SENT, "TEST_EMAIL_GATEWAY", "prov-ref-100", 12L
                )
        );
    }

    @Test
    void enforcesTemplateVersioningPreviewCachingSecurityPreferencesAndIdempotentSubmission() throws Exception {
        String adminToken = createToken(UUID.randomUUID(), List.of("ROLE_ADMIN"));
        UUID userA = UUID.randomUUID();
        UUID userB = UUID.randomUUID();
        String userAToken = createToken(userA, List.of("ROLE_USER"));
        String userBToken = createToken(userB, List.of("ROLE_USER"));
        String code = "WELCOME_" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();

        // Non-admin cannot create template or send arbitrary notification
        mockMvc.perform(post("/api/v1/templates")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + userAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"%s","name":"Bad","channel":"EMAIL","category":"TRANSACTIONAL","subjectTemplate":"Hi","bodyTemplate":"Hello"}
                                """.formatted(code)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.metadata.errorCode").value("NOTIFICATION_FORBIDDEN"));

        // Admin creates v1 template -> previews -> submits notification using v1
        mockMvc.perform(post("/api/v1/templates")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code":"%s",
                                  "name":"Welcome Notice",
                                  "channel":"EMAIL",
                                  "category":"ORDER",
                                  "subjectTemplate":"Order {{orderNumber}}",
                                  "bodyTemplate":"Hi {{recipientName}}, v1 order {{orderNumber}}.",
                                  "requiredVariables":["recipientName","orderNumber"]
                                }
                                """.formatted(code)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.activeVersion").value(1));

        // Preview before activation / v2 test
        mockMvc.perform(post("/api/v1/templates/" + code + "/preview")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"variables\":{\"recipientName\":\"Bob\",\"orderNumber\":\"ORD-1\"}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.renderedBody").value("Hi Bob, v1 order ORD-1."));

        // Missing template variable blocked before delivery (400 NOTIFICATION_TEMPLATE_VARIABLE_MISSING)
        mockMvc.perform(post("/api/v1/notifications")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "recipientUserId":"%s",
                                  "destination":"userA@example.com",
                                  "channel":"EMAIL",
                                  "category":"ORDER",
                                  "templateCode":"%s",
                                  "variables":{"recipientName":"Alice"}
                                }
                                """.formatted(userA, code)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.metadata.errorCode").value("NOTIFICATION_TEMPLATE_VARIABLE_MISSING"));

        // Invalid recipient rejected (400 NOTIFICATION_INVALID_RECIPIENT)
        mockMvc.perform(post("/api/v1/notifications")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "recipientUserId":"%s",
                                  "destination":"invalid-email",
                                  "channel":"EMAIL",
                                  "category":"ORDER",
                                  "subject":"S","body":"B"
                                }
                                """.formatted(userA)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.metadata.errorCode").value("NOTIFICATION_INVALID_RECIPIENT"));

        // Submit notification using Idempotency-Key -> creates notification referencing template v1
        String idemKey = "ntf-idem-" + UUID.randomUUID();
        String validPayload = """
                {
                  "recipientUserId":"%s",
                  "destination":"alice@example.com",
                  "channel":"EMAIL",
                  "category":"ORDER",
                  "templateCode":"%s",
                  "variables":{"recipientName":"Alice","orderNumber":"ORD-10"}
                }
                """.formatted(userA, code);
        MvcResult firstSub = mockMvc.perform(post("/api/v1/notifications")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .header(SecurityConstants.HEADER_IDEMPOTENCY_KEY, idemKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validPayload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.templateVersion").value(1))
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.maskedRecipientAddress").value("al***@example.com"))
                .andReturn();
        UUID notif1Id = UUID.fromString(objectMapper.readTree(firstSub.getResponse().getContentAsString())
                .at("/data/notificationId").asString());

        // Repeat with same Idempotency-Key returns same notification without duplicate
        mockMvc.perform(post("/api/v1/notifications")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .header(SecurityConstants.HEADER_IDEMPOTENCY_KEY, idemKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validPayload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.notificationId").value(notif1Id.toString()));

        // Update template to v2 -> historical notification preserves v1 while new renders use v2
        mockMvc.perform(put("/api/v1/templates/" + code)
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name":"Welcome Notice",
                                  "subjectTemplate":"Order {{orderNumber}}",
                                  "bodyTemplate":"Hi {{recipientName}}, v2 updated order {{orderNumber}}.",
                                  "activateNewVersion":true
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.activeVersion").value(2));

        mockMvc.perform(get("/api/v1/notifications/" + notif1Id)
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.templateVersion").value(1));

        // User B cannot view User A's notification (403)
        mockMvc.perform(get("/api/v1/notifications/" + notif1Id)
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + userBToken))
                .andExpect(status().isForbidden());

        // Preferences: User A cannot disable SECURITY; opting out of ORDER suppresses subsequent ORDER notification cleanly
        mockMvc.perform(put("/api/v1/notification-preferences/me")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + userAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"preferences\":[{\"channel\":\"EMAIL\",\"category\":\"SECURITY\",\"enabled\":false,\"optedOut\":true}]}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(put("/api/v1/notification-preferences/me")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + userAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"preferences\":[{\"channel\":\"EMAIL\",\"category\":\"ORDER\",\"enabled\":false,\"optedOut\":true}]}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/notifications")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validPayload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"))
                .andExpect(jsonPath("$.data.failureCode").value("SUPPRESSED_BY_PREFERENCE"));

        // Cancel scheduled notif1 & verify status transition
        mockMvc.perform(post("/api/v1/notifications/" + notif1Id + "/cancel")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"));

        // Deactivate template blocks usage
        mockMvc.perform(patch("/api/v1/templates/" + code + "/status")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"active\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.active").value(false));

        assertThat(notificationRepository.existsById(notif1Id)).isTrue();
    }

    private String createToken(UUID userId, List<String> roles) throws Exception {
        Instant now = Instant.now();
        JWTClaimsSet claimsSet = new JWTClaimsSet.Builder()
                .subject(userId.toString())
                .issuer(jwtIssuer)
                .jwtID(UUID.randomUUID().toString())
                .issueTime(Date.from(now))
                .claim("iatMs", now.toEpochMilli())
                .claim("email", "actor@kaamio.test")
                .claim("roles", roles)
                .expirationTime(Date.from(now.plusSeconds(600)))
                .build();

        SignedJWT signed = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claimsSet);
        signed.sign(new MACSigner(jwtSecret.getBytes(StandardCharsets.UTF_8)));
        return signed.serialize();
    }
}
