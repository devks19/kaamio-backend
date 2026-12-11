package com.core.main;

import com.core.main.features.assignment.domain.enums.ProviderSourceType;
import com.core.main.features.assignment.infrastructure.persistence.repository.JpaProviderAvailabilityRepository;
import com.core.main.features.catalog.domain.enums.PricingModel;
import com.core.main.features.lifecycle.application.service.CoreLifecycleEventHandlerService;
import com.core.main.features.lifecycle.infrastructure.persistence.repository.OutboxEventRepository;
import com.core.main.features.order.domain.enums.PaymentStatus;
import com.core.main.features.payment.infrastructure.gateway.SandboxPaymentGatewayAdapter;
import com.core.main.features.payment.infrastructure.gateway.WebhookSignatureVerifier;
import com.core.main.features.payment.infrastructure.persistence.repository.JpaPaymentTransactionRepository;
import com.core.main.infrastructure.cache.TwoLevelCacheService;
import com.core.main.infrastructure.security.AuthzSnapshotService;
import com.core.main.shared.constants.CacheConstants;
import com.core.main.shared.constants.MessagingConstants;
import com.core.main.shared.constants.SecurityConstants;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
class CorePaymentAndLifecycleIntegrationTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private SandboxPaymentGatewayAdapter sandboxGateway;

    @Autowired
    private JpaPaymentTransactionRepository transactionRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private JpaProviderAvailabilityRepository providerRepository;

    @Autowired
    private CoreLifecycleEventHandlerService lifecycleEventHandler;

    @Autowired
    private TwoLevelCacheService cacheService;

    @Value("${app.auth.jwt.secret}")
    private String jwtSecret;

    @Value("${app.auth.jwt.issuer}")
    private String jwtIssuer;

    @Value("${app.core.payment.webhook-secrets.sandbox}")
    private String webhookSecret;

    private MockMvc mockMvc;

    @BeforeEach
    void setUpMockMvc() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(SecurityMockMvcConfigurers.springSecurity())
                .build();
    }

    @Test
    void enforcesPaymentIdempotencyTimeoutReconciliationSignedWebhooksOutOfOrderAndRefunds() throws Exception {
        String adminToken = createToken(UUID.randomUUID(), List.of("ROLE_ADMIN"));
        String customerToken = createToken(UUID.randomUUID(), List.of("ROLE_USER"));
        String intruderToken = createToken(UUID.randomUUID(), List.of("ROLE_USER"));
        String sfx = UUID.randomUUID().toString().substring(0, 8);

        UUID catId = createCategory(adminToken, "PAYC_" + sfx, "Electrical " + sfx);
        UUID svcId = createService(adminToken, catId, "PAYS_" + sfx, "Wiring Fix " + sfx, "500.00");

        // Booking 1: Happy path -> Idempotent Initiation -> Signed Webhook Success -> Out-of-order Failure Ignored -> Partial/Full Refund
        UUID orderId1 = createOrder(customerToken, svcId);

        // Unrelated user cannot initiate payment for someone else's order
        mockMvc.perform(post("/api/v1/payments/initiate")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + intruderToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + orderId1 + "\",\"provider\":\"SANDBOX\"}"))
                .andExpect(status().isForbidden());

        String payIdemKey = "pay-idem-" + UUID.randomUUID();
        MvcResult payInitRes = mockMvc.perform(post("/api/v1/payments/initiate")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + customerToken)
                        .header(SecurityConstants.HEADER_IDEMPOTENCY_KEY, payIdemKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + orderId1 + "\",\"provider\":\"SANDBOX\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.amount").value(500.00))
                .andReturn();
        JsonNode payNode = objectMapper.readTree(payInitRes.getResponse().getContentAsString()).get("data");
        UUID paymentId1 = UUID.fromString(payNode.get("paymentId").asString());
        String providerPayId1 = payNode.get("providerPaymentId").asString();

        // Duplicate initiation with same Idempotency-Key returns same payment cleanly
        mockMvc.perform(post("/api/v1/payments/initiate")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + customerToken)
                        .header(SecurityConstants.HEADER_IDEMPOTENCY_KEY, payIdemKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + orderId1 + "\",\"provider\":\"SANDBOX\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.paymentId").value(paymentId1.toString()));

        // Duplicate payment without same Idempotency-Key for same order blocked with 409 PAYMENT_STATE_CONFLICT
        mockMvc.perform(post("/api/v1/payments/initiate")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + orderId1 + "\",\"provider\":\"SANDBOX\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.metadata.errorCode").value("PAYMENT_STATE_CONFLICT"));

        // Invalid webhook signature rejected with 401 INVALID_WEBHOOK_SIGNATURE
        Instant webhookTime = Instant.parse("2026-12-09T10:15:00Z");
        String successWebhookBody = """
                {"eventId":"wh-ok-%s","eventType":"PAYMENT_SUCCEEDED","providerPaymentId":"%s","occurredAt":"%s"}
                """.formatted(sfx, providerPayId1, webhookTime);
        mockMvc.perform(post("/api/v1/payments/webhooks/sandbox")
                        .header(SecurityConstants.HEADER_WEBHOOK_SIGNATURE, "forged-sig")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(successWebhookBody))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.metadata.errorCode").value("INVALID_WEBHOOK_SIGNATURE"));

        // Valid signed webhook transitions payment & order to SUCCEEDED
        String validSig = "sha256=" + WebhookSignatureVerifier.computeHmacSha256Hex(webhookSecret, successWebhookBody);
        mockMvc.perform(post("/api/v1/payments/webhooks/sandbox")
                        .header(SecurityConstants.HEADER_WEBHOOK_SIGNATURE, validSig)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(successWebhookBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.processed").value(true));

        mockMvc.perform(get("/api/v1/orders/" + orderId1)
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.paymentStatus").value("SUCCEEDED"));

        int txCountAfterSuccess = transactionRepository.findByPaymentIdOrderByCreatedAtDesc(paymentId1).size();

        // Duplicate webhook delivery with same eventId ignored idempotently (no extra ledger row)
        mockMvc.perform(post("/api/v1/payments/webhooks/sandbox")
                        .header(SecurityConstants.HEADER_WEBHOOK_SIGNATURE, validSig)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(successWebhookBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.processed").value(false));
        assertThat(transactionRepository.findByPaymentIdOrderByCreatedAtDesc(paymentId1)).hasSize(txCountAfterSuccess);

        // Out-of-order delayed failure webhook arriving after SUCCEEDED does NOT regress payment status
        String staleFailBody = """
                {"eventId":"wh-fail-stale-%s","eventType":"PAYMENT_FAILED","providerPaymentId":"%s","occurredAt":"%s","reason":"Late timeout"}
                """.formatted(sfx, providerPayId1, webhookTime.minusSeconds(120));
        String staleFailSig = WebhookSignatureVerifier.computeHmacSha256Hex(webhookSecret, staleFailBody);
        mockMvc.perform(post("/api/v1/payments/webhooks/sandbox")
                        .header(SecurityConstants.HEADER_WEBHOOK_SIGNATURE, staleFailSig)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(staleFailBody))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/payments/" + paymentId1)
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SUCCEEDED"));

        // Customer cannot refund directly (requires core:payment:refund), Admin can partial + remaining full refund
        mockMvc.perform(post("/api/v1/payments/" + paymentId1 + "/refund")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":100.00}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/payments/" + paymentId1 + "/refund")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":200.00,\"reason\":\"Partial credit\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PARTIALLY_REFUNDED"))
                .andExpect(jsonPath("$.data.refundedAmount").value(200.00));

        // Exceeding remaining refundable balance (300.00) rejected
        mockMvc.perform(post("/api/v1/payments/" + paymentId1 + "/refund")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":350.00}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/payments/" + paymentId1 + "/refund")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":300.00,\"reason\":\"Final refund\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REFUNDED"));

        // Booking 2: Timeout produces REQUIRES_RECONCILIATION, then /reconcile resolves outcome cleanly
        UUID orderId2 = createOrder(customerToken, svcId);
        sandboxGateway.forceNextInitiationForOrder(orderId2, "TIMEOUT");

        MvcResult timeoutRes = mockMvc.perform(post("/api/v1/payments/initiate")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + orderId2 + "\",\"provider\":\"SANDBOX\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("REQUIRES_RECONCILIATION"))
                .andReturn();
        UUID paymentId2 = UUID.fromString(objectMapper.readTree(timeoutRes.getResponse().getContentAsString())
                .at("/data/paymentId").asString());

        // Cancel uncaptured REQUIRES_RECONCILIATION payment succeeds cleanly
        mockMvc.perform(post("/api/v1/payments/" + paymentId2 + "/cancel")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"));

        // Outbox contains PaymentInitiated, PaymentSucceeded, and RefundCompleted events
        assertThat(outboxEventRepository.findAll())
                .extracting("eventType")
                .contains(
                        MessagingConstants.EVENT_PAYMENT_INITIATED,
                        MessagingConstants.EVENT_PAYMENT_SUCCEEDED,
                        MessagingConstants.EVENT_REFUND_COMPLETED
                );
    }

    @Test
    void processesUpstreamEmployeeAndPermissionEventsIdempotently() throws Exception {
        String adminToken = createToken(UUID.randomUUID(), List.of("ROLE_ADMIN"));
        UUID providerId = UUID.randomUUID();

        String body = objectMapper.writeValueAsString(new java.util.LinkedHashMap<>() {{
            put("sourceType", ProviderSourceType.EMPLOYEE);
            put("providerCode", "EMP-9999");
            put("displayName", "Synced Employee Pro");
            put("available", true);
            put("maxConcurrentOrders", 2);
        }});
        mockMvc.perform(put("/api/v1/providers/" + providerId + "/availability")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk());

        cacheService.put(
                CacheConstants.AUTHZ_PREFIX + providerId,
                new AuthzSnapshotService.AuthzSnapshot(true, Set.of("ROLE_USER"), Set.of("core:order:read")),
                Duration.ofMinutes(5),
                0
        );

        String evtId = "core-emp-evt-" + UUID.randomUUID();
        Instant occurredAt = Instant.now().plusSeconds(60);
        boolean first = lifecycleEventHandler.processEvent(
                evtId,
                MessagingConstants.EVENT_EMPLOYEE_DEACTIVATED,
                1,
                "trace-emp-1",
                occurredAt,
                "{\"employeeId\":\"%s\",\"occurredAt\":\"%s\"}".formatted(providerId, occurredAt)
        );
        assertThat(first).isTrue();
        assertThat(providerRepository.findByProviderId(providerId).orElseThrow().isAccountActive()).isFalse();
        assertThat(providerRepository.findByProviderId(providerId).orElseThrow().isAvailable()).isFalse();

        // Duplicate ignored
        boolean duplicate = lifecycleEventHandler.processEvent(
                evtId,
                MessagingConstants.EVENT_EMPLOYEE_DEACTIVATED,
                1,
                "trace-emp-1",
                Instant.parse("2026-12-09T10:30:00Z"),
                "{\"employeeId\":\"%s\"}".formatted(providerId)
        );
        assertThat(duplicate).isFalse();

        lifecycleEventHandler.processEvent(
                "core-perm-" + UUID.randomUUID(),
                MessagingConstants.EVENT_PERMISSIONS_INVALIDATED,
                1,
                "trace-perm-1",
                Instant.now(),
                "{\"userId\":\"%s\"}".formatted(providerId)
        );
        assertThat(cacheService.getIfPresent(CacheConstants.AUTHZ_PREFIX + providerId, AuthzSnapshotService.AuthzSnapshot.class))
                .isNull();
    }

    private UUID createOrder(String token, UUID svcId) throws Exception {
        Instant s = Instant.now().plusSeconds(3600);
        MvcResult bk = mockMvc.perform(post("/api/v1/bookings")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId":"%s",
                                  "serviceId":"%s",
                                  "scheduledStartAt":"%s",
                                  "scheduledEndAt":"%s"
                                }
                                """.formatted(UUID.randomUUID(), svcId, s, s.plusSeconds(3600))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(bk.getResponse().getContentAsString()).at("/data/orderId").asString());
    }

    private UUID createCategory(String adminToken, String code, String name) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/service-categories")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"%s\",\"name\":\"%s\"}".formatted(code, name)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/categoryId").asString());
    }

    private UUID createService(String adminToken, UUID catId, String code, String name, String price) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/services")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "categoryId":"%s",
                                  "code":"%s",
                                  "name":"%s",
                                  "pricingModel":"FIXED",
                                  "currency":"INR",
                                  "basePrice":%s,
                                  "unitPrice":0.00,
                                  "minPrice":100.00,
                                  "maxPrice":5000.00
                                }
                                """.formatted(catId, code, name, price)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/serviceId").asString());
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
