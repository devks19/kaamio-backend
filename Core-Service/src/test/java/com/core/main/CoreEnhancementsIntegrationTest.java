package com.core.main;

import com.core.main.features.assignment.domain.enums.ProviderSourceType;
import com.core.main.features.catalog.domain.enums.PricingModel;
import com.core.main.features.order.application.service.BookingOrderService;
import com.core.main.features.order.domain.enums.BookingStatus;
import com.core.main.features.order.domain.enums.OrderStatus;
import com.core.main.features.order.domain.enums.PaymentStatus;
import com.core.main.features.order.infrastructure.persistence.entity.BookingEntity;
import com.core.main.features.order.infrastructure.persistence.repository.JpaBookingRepository;
import com.core.main.features.order.infrastructure.persistence.repository.JpaOrderRepository;
import com.core.main.features.payment.application.service.PaymentService;
import com.core.main.features.payment.infrastructure.gateway.SandboxPaymentGatewayAdapter;
import com.core.main.features.payment.infrastructure.gateway.WebhookSignatureVerifier;
import com.core.main.features.payment.infrastructure.persistence.entity.PaymentEntity;
import com.core.main.features.payment.infrastructure.persistence.repository.JpaPaymentRepository;
import com.core.main.infrastructure.config.CoreProperties;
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
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
class CoreEnhancementsIntegrationTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JpaBookingRepository bookingRepository;

    @Autowired
    private JpaOrderRepository orderRepository;

    @Autowired
    private JpaPaymentRepository paymentRepository;

    @Autowired
    private CoreProperties coreProperties;

    @Autowired
    private SandboxPaymentGatewayAdapter sandboxGateway;

    @Autowired
    private BookingOrderService bookingOrderService;

    @Autowired
    private PaymentService paymentService;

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
    void supportsPricingRuleAndCalculationHistoryOverlapPreventionOrderItemsAndExpiry() throws Exception {
        String adminToken = createToken(UUID.randomUUID(), List.of("ROLE_ADMIN"));
        UUID custAuthId = UUID.randomUUID();
        String customerToken = createToken(custAuthId, List.of("ROLE_USER"));
        String sfx = UUID.randomUUID().toString().substring(0, 8);

        UUID catId = createCategory(adminToken, "ENC_" + sfx, "Renovation " + sfx);
        UUID svc1Id = createService(adminToken, catId, "ENS1_" + sfx, "Tile Work " + sfx,
                PricingModel.HOURLY, "100.00", "200.00");
        UUID svc2Id = createService(adminToken, catId, "ENS2_" + sfx, "Grouting " + sfx,
                PricingModel.FIXED, "300.00", "0.00");

        // 1. Pricing history starts at version 1 + Quote preview creates calculation audit entry
        mockMvc.perform(post("/api/v1/services/" + svc1Id + "/pricing/calculate")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":2}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.referenceType").value("QUOTE_PREVIEW"))
                .andExpect(jsonPath("$.data.pricingVersion").value(1))
                .andExpect(jsonPath("$.data.totalAmount").value(500.00));

        // Update pricing -> records pricingVersion=2 in history
        mockMvc.perform(put("/api/v1/services/" + svc1Id + "/pricing")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "pricingModel":"HOURLY",
                                  "currency":"INR",
                                  "basePrice":150.00,
                                  "unitPrice":250.00,
                                  "minPrice":100.00,
                                  "maxPrice":5000.00,
                                  "taxRatePercent":0.00,
                                  "platformFeePercent":0.00,
                                  "changeReason":"Seasonal rate update"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pricingVersion").value(2));

        mockMvc.perform(get("/api/v1/services/" + svc1Id + "/pricing/history")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.metadata.pagination.totalElements").value(2))
                .andExpect(jsonPath("$.data[0].pricingVersion").value(2))
                .andExpect(jsonPath("$.data[0].changeReason").value("Seasonal rate update"))
                .andExpect(jsonPath("$.data[1].pricingVersion").value(1));

        // Calculation audit endpoint restricted to privileged role
        mockMvc.perform(get("/api/v1/services/" + svc1Id + "/pricing/calculations")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/services/" + svc1Id + "/pricing/calculations")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.metadata.pagination.totalElements").value(1));

        // 2. Customer overlapping booking prevention
        UUID customerId = UUID.randomUUID();
        Instant start1 = Instant.now().plusSeconds(3600);
        Instant end1 = start1.plusSeconds(3600);

        MvcResult bk1Res = mockMvc.perform(post("/api/v1/bookings")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId":"%s",
                                  "serviceId":"%s",
                                  "quantity":1,
                                  "scheduledStartAt":"%s",
                                  "scheduledEndAt":"%s"
                                }
                                """.formatted(customerId, svc1Id, start1, end1)))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode bk1 = objectMapper.readTree(bk1Res.getResponse().getContentAsString()).get("data");
        UUID booking1Id = UUID.fromString(bk1.get("bookingId").asString());
        UUID order1Id = UUID.fromString(bk1.get("orderId").asString());

        // Overlapping window for SAME customer rejected with 409 BOOKING_UNAVAILABLE
        mockMvc.perform(post("/api/v1/bookings")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId":"%s",
                                  "serviceId":"%s",
                                  "quantity":1,
                                  "scheduledStartAt":"%s",
                                  "scheduledEndAt":"%s"
                                }
                                """.formatted(customerId, svc2Id, start1.plusSeconds(900), end1.plusSeconds(900))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.metadata.errorCode").value("BOOKING_UNAVAILABLE"));

        // Non-overlapping window for SAME customer succeeds (will be used to test expiry below)
        MvcResult bk2Res = mockMvc.perform(post("/api/v1/bookings")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId":"%s",
                                  "serviceId":"%s",
                                  "quantity":1,
                                  "scheduledStartAt":"%s",
                                  "scheduledEndAt":"%s"
                                }
                                """.formatted(customerId, svc2Id, end1.plusSeconds(600), end1.plusSeconds(4200))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID booking2Id = UUID.fromString(objectMapper.readTree(bk2Res.getResponse().getContentAsString())
                .at("/data/bookingId").asString());
        UUID order2Id = UUID.fromString(objectMapper.readTree(bk2Res.getResponse().getContentAsString())
                .at("/data/orderId").asString());

        // 3. Order item add -> update -> remove lifecycle & total recomputation (svc1 v2: 150 + 250*1 = 400.00; add svc2: 300.00 -> total 700.00)
        MvcResult addRes = mockMvc.perform(post("/api/v1/orders/" + order1Id + "/items")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"serviceId\":\"" + svc2Id + "\",\"quantity\":1,\"notes\":\"Extra grout\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.totalAmount").value(700.00))
                .andExpect(jsonPath("$.data.items.length()").value(2))
                .andReturn();
        UUID secondItemId = UUID.fromString(objectMapper.readTree(addRes.getResponse().getContentAsString())
                .at("/data/items/1/itemId").asString());

        // Update first item qty to 2 (svc1 v2: 150 + 250*2 = 650.00 + 300.00 = 950.00)
        UUID firstItemId = UUID.fromString(objectMapper.readTree(addRes.getResponse().getContentAsString())
                .at("/data/items/0/itemId").asString());
        mockMvc.perform(patch("/api/v1/orders/" + order1Id + "/items/" + firstItemId)
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":2}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalAmount").value(950.00));

        // Remove second item -> back to 650.00; attempting to remove final item rejected
        mockMvc.perform(delete("/api/v1/orders/" + order1Id + "/items/" + secondItemId)
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalAmount").value(650.00))
                .andExpect(jsonPath("$.data.items.length()").value(1));

        mockMvc.perform(delete("/api/v1/orders/" + order1Id + "/items/" + firstItemId)
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isBadRequest());

        // Confirm order1 -> item mutation rejected once CONFIRMED
        mockMvc.perform(post("/api/v1/bookings/" + booking1Id + "/confirm")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/orders/" + order1Id + "/items")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"serviceId\":\"" + svc2Id + "\",\"quantity\":1}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.metadata.errorCode").value("ORDER_INVALID_STATE_TRANSITION"));

        // 4. Expiry workflow: force booking2 past expiresAt -> confirm blocked -> sweep expires booking2 & order2
        BookingEntity overdue = bookingRepository.findById(booking2Id).orElseThrow();
        overdue.setExpiresAt(Instant.now().minusSeconds(60));
        bookingRepository.saveAndFlush(overdue);

        mockMvc.perform(post("/api/v1/bookings/" + booking2Id + "/confirm")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.metadata.errorCode").value("BOOKING_UNAVAILABLE"));

        mockMvc.perform(post("/api/v1/bookings/expire-overdue")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.expiredCount").value(org.hamcrest.Matchers.greaterThanOrEqualTo(1)));

        assertThat(bookingRepository.findById(booking2Id).orElseThrow().getStatus()).isEqualTo(BookingStatus.EXPIRED);
        assertThat(orderRepository.findById(order2Id).orElseThrow().getStatus()).isEqualTo(OrderStatus.EXPIRED);
    }

    @Test
    void supportsProviderDiscoveryPaymentListingScheduledReconciliationAndEqualPartialRefunds() throws Exception {
        String adminToken = createToken(UUID.randomUUID(), List.of("ROLE_ADMIN"));
        String customerAToken = createToken(UUID.randomUUID(), List.of("ROLE_USER"));
        String customerBToken = createToken(UUID.randomUUID(), List.of("ROLE_USER"));
        String sfx = UUID.randomUUID().toString().substring(0, 8);

        UUID catId = createCategory(adminToken, "DISC_" + sfx, "Discovery " + sfx);
        UUID svcId = createService(adminToken, catId, "DISCS_" + sfx, "Repair " + sfx,
                PricingModel.FIXED, "400.00", "0.00");

        UUID pNear = UUID.randomUUID();
        UUID pFar = UUID.randomUUID();
        UUID pOutOfRadius = UUID.randomUUID();
        registerProvider(adminToken, pNear, "Close Pro", 12.9718, 77.5948, 15.0, svcId);
        registerProvider(adminToken, pFar, "Outer Bengaluru Pro", 12.9900, 77.6200, 25.0, svcId);
        registerProvider(adminToken, pOutOfRadius, "Delhi Pro", 28.6139, 77.2090, 25.0, svcId);

        mockMvc.perform(get("/api/v1/providers/discover")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + customerAToken)
                        .param("serviceId", svcId.toString())
                        .param("latitude", "12.9716")
                        .param("longitude", "77.5946")
                        .param("radiusKm", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].providerId").value(pNear.toString()))
                .andExpect(jsonPath("$.data[1].providerId").value(pFar.toString()));

        // Payment listing isolation & equal-amount partial refunds + scheduled reconciliation
        UUID orderA = createDirectOrder(customerAToken, svcId);
        UUID orderB = createDirectOrder(customerBToken, svcId);

        MvcResult payARes = mockMvc.perform(post("/api/v1/payments/initiate")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + customerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + orderA + "\",\"provider\":\"SANDBOX\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        UUID payAId = UUID.fromString(objectMapper.readTree(payARes.getResponse().getContentAsString()).at("/data/paymentId").asString());
        String provPayAId = objectMapper.readTree(payARes.getResponse().getContentAsString()).at("/data/providerPaymentId").asString();

        String whBody = "{\"eventId\":\"wh-disc-%s\",\"eventType\":\"PAYMENT_SUCCEEDED\",\"providerPaymentId\":\"%s\"}".formatted(sfx, provPayAId);
        String whSig = WebhookSignatureVerifier.computeHmacSha256Hex(webhookSecret, whBody);
        mockMvc.perform(post("/api/v1/payments/webhooks/sandbox")
                        .header(SecurityConstants.HEADER_WEBHOOK_SIGNATURE, whSig)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(whBody))
                .andExpect(status().isOk());

        // Two equal 100.00 partial refunds (first idempotent replay, second separate call without shared key)
        String refundIdem = "ref-idem-" + UUID.randomUUID();
        mockMvc.perform(post("/api/v1/payments/" + payAId + "/refund")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .header(SecurityConstants.HEADER_IDEMPOTENCY_KEY, refundIdem)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":100.00,\"reason\":\"First partial\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.refundedAmount").value(100.00));

        // Same Idempotency-Key -> replayed, refundedAmount stays 100.00
        mockMvc.perform(post("/api/v1/payments/" + payAId + "/refund")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .header(SecurityConstants.HEADER_IDEMPOTENCY_KEY, refundIdem)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":100.00,\"reason\":\"First partial\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.refundedAmount").value(100.00));

        // Second separate 100.00 partial refund (different/no key) succeeds to 200.00
        mockMvc.perform(post("/api/v1/payments/" + payAId + "/refund")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":100.00,\"reason\":\"Second partial\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.refundedAmount").value(200.00));

        // Payment B times out -> REQUIRES_RECONCILIATION -> visible in customer B list & admin filtered list -> manual reconcile completes
        sandboxGateway.forceNextInitiationForOrder(orderB, "TIMEOUT");
        MvcResult payBRes = mockMvc.perform(post("/api/v1/payments/initiate")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + customerBToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + orderB + "\",\"provider\":\"SANDBOX\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("REQUIRES_RECONCILIATION"))
                .andReturn();
        UUID payBId = UUID.fromString(objectMapper.readTree(payBRes.getResponse().getContentAsString()).at("/data/paymentId").asString());

        // Customer A sees only Customer A's payment
        mockMvc.perform(get("/api/v1/payments")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + customerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.metadata.pagination.totalElements").value(1))
                .andExpect(jsonPath("$.data[0].paymentId").value(payAId.toString()));

        // Admin filters REQUIRES_RECONCILIATION payments cleanly
        mockMvc.perform(get("/api/v1/payments")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .param("status", "REQUIRES_RECONCILIATION"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].paymentId").value(org.hamcrest.Matchers.hasItem(payBId.toString())));

        // Payment C simulates gateway holding a providerPaymentId in REQUIRES_RECONCILIATION -> background sweeper resolves to SUCCEEDED
        UUID orderC = createDirectOrder(customerBToken, svcId);
        MvcResult payCRes = mockMvc.perform(post("/api/v1/payments/initiate")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + customerBToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + orderC + "\",\"provider\":\"SANDBOX\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        UUID payCId = UUID.fromString(objectMapper.readTree(payCRes.getResponse().getContentAsString()).at("/data/paymentId").asString());
        String provPayCId = objectMapper.readTree(payCRes.getResponse().getContentAsString()).at("/data/providerPaymentId").asString();

        PaymentEntity payCEntity = paymentRepository.findById(payCId).orElseThrow();
        payCEntity.setStatus(PaymentStatus.REQUIRES_RECONCILIATION);
        paymentRepository.saveAndFlush(payCEntity);
        sandboxGateway.setSimulatedStatus(provPayCId, PaymentStatus.SUCCEEDED);

        java.time.Duration originalMinAge = coreProperties.getPayment().getReconciliationMinAge();
        try {
            coreProperties.getPayment().setReconciliationMinAge(java.time.Duration.ZERO);
            int reconciledCount = paymentService.reconcilePendingPayments();
            assertThat(reconciledCount).isGreaterThanOrEqualTo(1);
        } finally {
            coreProperties.getPayment().setReconciliationMinAge(originalMinAge);
        }

        mockMvc.perform(get("/api/v1/payments/" + payCId)
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + customerBToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SUCCEEDED"));
    }

    private UUID createDirectOrder(String token, UUID svcId) throws Exception {
        Instant s = Instant.now().plusSeconds(7200);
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

    private UUID createService(
            String adminToken, UUID catId, String code, String name, PricingModel model, String base, String unit
    ) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/services")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "categoryId":"%s",
                                  "code":"%s",
                                  "name":"%s",
                                  "pricingModel":"%s",
                                  "currency":"INR",
                                  "basePrice":%s,
                                  "unitPrice":%s,
                                  "minPrice":50.00,
                                  "maxPrice":5000.00
                                }
                                """.formatted(catId, code, name, model, base, unit)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/serviceId").asString());
    }

    private void registerProvider(
            String adminToken, UUID providerId, String name, double lat, double lon, double radiusKm, UUID svcId
    ) throws Exception {
        String body = objectMapper.writeValueAsString(new java.util.LinkedHashMap<>() {{
            put("sourceType", ProviderSourceType.CONTRACTOR);
            put("providerCode", "PRV-" + providerId.toString().substring(0, 6));
            put("displayName", name);
            put("available", true);
            put("latitude", lat);
            put("longitude", lon);
            put("serviceRadiusKm", radiusKm);
            put("maxConcurrentOrders", 3);
            put("rating", 4.90);
            put("capableServiceIds", Set.of(svcId));
        }});
        mockMvc.perform(put("/api/v1/providers/" + providerId + "/availability")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk());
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
