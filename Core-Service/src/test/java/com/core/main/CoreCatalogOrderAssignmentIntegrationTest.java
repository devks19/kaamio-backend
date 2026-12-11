package com.core.main;

import com.core.main.features.assignment.domain.enums.ProviderSourceType;
import com.core.main.features.assignment.infrastructure.persistence.repository.JpaProviderAvailabilityRepository;
import com.core.main.features.catalog.domain.enums.PricingModel;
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
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
class CoreCatalogOrderAssignmentIntegrationTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JpaProviderAvailabilityRepository providerAvailabilityRepository;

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
    void preservesPricingSnapshotWhenCatalogChangesAndEnforcesIdempotentRequestsAndBookings() throws Exception {
        String adminToken = createToken(UUID.randomUUID(), List.of("ROLE_ADMIN"));
        UUID custAuthId = UUID.randomUUID();
        String customerToken = createToken(custAuthId, List.of("ROLE_USER"));
        String otherCustomerToken = createToken(UUID.randomUUID(), List.of("ROLE_USER"));
        String sfx = UUID.randomUUID().toString().substring(0, 8);

        // Non-admin cannot create category or service
        mockMvc.perform(post("/api/v1/service-categories")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"PLUMB\",\"name\":\"Plumbing\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.metadata.errorCode").value("CORE_FORBIDDEN"));

        UUID categoryId = createCategory(adminToken, "CAT_" + sfx, "Home Repair " + sfx);
        UUID serviceId = createService(adminToken, categoryId, "SVC_" + sfx, "AC Repair " + sfx,
                PricingModel.HOURLY, "100.00", "200.00", "100.00", "2000.00", "18.00", "10.00");

        // Warm catalog & pricing cache then retrieve
        mockMvc.perform(get("/api/v1/services/" + serviceId)
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pricingVersion").value(1));

        // Service Request lifecycle: DRAFT -> PATCH -> SUBMIT
        UUID customerId = UUID.randomUUID();
        MvcResult reqRes = mockMvc.perform(post("/api/v1/service-requests")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerId":"%s","serviceId":"%s","requestedQuantity":2,"latitude":12.9716,"longitude":77.5946,"notes":"Leak check"}
                                """.formatted(customerId, serviceId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andReturn();
        UUID requestId = UUID.fromString(objectMapper.readTree(reqRes.getResponse().getContentAsString())
                .at("/data/requestId").asString());

        // Other customer cannot view or modify this service request
        mockMvc.perform(get("/api/v1/service-requests/" + requestId)
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + otherCustomerToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/service-requests/" + requestId + "/submit")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SUBMITTED"));

        // Submit booking with Idempotency-Key using pricingVersion=1 (subtotal = 100+200*2=500, fee=50, tax=18%*550=99, total=649.00)
        Instant start = Instant.now().plusSeconds(3600);
        Instant end = start.plusSeconds(7200);
        String bookingPayload = """
                {
                  "serviceRequestId":"%s",
                  "customerId":"%s",
                  "serviceId":"%s",
                  "quantity":2,
                  "scheduledStartAt":"%s",
                  "scheduledEndAt":"%s",
                  "latitude":12.9716,
                  "longitude":77.5946
                }
                """.formatted(requestId, customerId, serviceId, start, end);

        String idemKey = "bk-idem-" + UUID.randomUUID();
        MvcResult firstBookingRes = mockMvc.perform(post("/api/v1/bookings")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .header(SecurityConstants.HEADER_IDEMPOTENCY_KEY, idemKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bookingPayload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.pricing.totalAmount").value(649.00))
                .andExpect(jsonPath("$.data.pricing.pricingVersion").value(1))
                .andReturn();
        JsonNode bookingJson = objectMapper.readTree(firstBookingRes.getResponse().getContentAsString()).get("data");
        UUID bookingId = UUID.fromString(bookingJson.get("bookingId").asString());
        UUID orderId = UUID.fromString(bookingJson.get("orderId").asString());

        // Same Idempotency-Key + same payload returns exact same booking without duplicate creation
        mockMvc.perform(post("/api/v1/bookings")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .header(SecurityConstants.HEADER_IDEMPOTENCY_KEY, idemKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bookingPayload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.bookingId").value(bookingId.toString()))
                .andExpect(jsonPath("$.data.orderId").value(orderId.toString()));

        // Same Idempotency-Key + DIFFERENT payload rejected with 409 IDEMPOTENCY_KEY_REUSED
        mockMvc.perform(post("/api/v1/bookings")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .header(SecurityConstants.HEADER_IDEMPOTENCY_KEY, idemKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId":"%s",
                                  "serviceId":"%s",
                                  "quantity":5,
                                  "scheduledStartAt":"%s",
                                  "scheduledEndAt":"%s"
                                }
                                """.formatted(customerId, serviceId, start.plusSeconds(10800), end.plusSeconds(10800))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.metadata.errorCode").value("IDEMPOTENCY_KEY_REUSED"));

        // Update catalog pricing rule (version 2 with 2x rates)
        mockMvc.perform(put("/api/v1/services/" + serviceId + "/pricing")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "pricingModel":"HOURLY",
                                  "currency":"INR",
                                  "basePrice":500.00,
                                  "unitPrice":800.00,
                                  "minPrice":500.00,
                                  "maxPrice":10000.00,
                                  "taxRatePercent":18.00,
                                  "platformFeePercent":10.00,
                                  "minQuantity":1,
                                  "maxQuantity":20
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pricingVersion").value(2));

        // Historical order MUST retain immutable v1 pricing snapshot (totalAmount 649.00, pricingVersionSnapshot 1)
        mockMvc.perform(get("/api/v1/orders/" + orderId)
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalAmount").value(649.00))
                .andExpect(jsonPath("$.data.pricingVersionSnapshot").value(1));
    }

    @Test
    void handlesConcurrentConfirmCancelRaceAndProviderAssignmentSaturationReassignRejectComplete() throws Exception {
        String adminToken = createToken(UUID.randomUUID(), List.of("ROLE_ADMIN"));
        UUID custAuthId = UUID.randomUUID();
        String customerToken = createToken(custAuthId, List.of("ROLE_USER"));
        String sfx = UUID.randomUUID().toString().substring(0, 8);

        UUID catId = createCategory(adminToken, "C2_" + sfx, "Deep Clean " + sfx);
        UUID svcId = createService(adminToken, catId, "S2_" + sfx, "Home Clean " + sfx,
                PricingModel.FIXED, "1000.00", "0.00", "100.00", "5000.00", "18.00", "0.00");

        // 1. Concurrent confirm vs cancel race
        Instant s1 = Instant.now().plusSeconds(3600);
        JsonNode raceBk = createDirectBooking(customerToken, svcId, UUID.randomUUID(), s1, s1.plusSeconds(3600), 12.9716, 77.5946);
        UUID raceBookingId = UUID.fromString(raceBk.get("bookingId").asString());

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Callable<Integer> confirmTask = () -> {
                ready.countDown();
                go.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(post("/api/v1/bookings/" + raceBookingId + "/confirm")
                                .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken))
                        .andReturn().getResponse().getStatus();
            };
            Callable<Integer> cancelTask = () -> {
                ready.countDown();
                go.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(post("/api/v1/bookings/" + raceBookingId + "/cancel")
                                .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"reason\":\"User changed mind\"}"))
                        .andReturn().getResponse().getStatus();
            };
            Future<Integer> fConfirm = pool.submit(confirmTask);
            Future<Integer> fCancel = pool.submit(cancelTask);
            ready.await(5, TimeUnit.SECONDS);
            go.countDown();

            int c1 = fConfirm.get(10, TimeUnit.SECONDS);
            int c2 = fCancel.get(10, TimeUnit.SECONDS);
            // Notice: if confirm runs first (200), cancel AFTER confirm IS valid (CONFIRMED -> CANCELLED = 200)!
            // Whereas if cancel runs first (200), confirm AFTER cancel MUST reject (CANCELLED -> CONFIRMED = 409)!
            assertThat(c1 == 200 || c2 == 200).isTrue();
            if (c2 == 200 && c1 != 200) {
                assertThat(c1).isEqualTo(409);
            }
        } finally {
            pool.shutdownNow();
        }

        // 2. Register providers: nearby capacity=1, far backup capacity=2
        UUID nearProvider = UUID.randomUUID();
        String nearProviderToken = createToken(nearProvider, List.of("ROLE_PROVIDER"));
        UUID backupProvider = UUID.randomUUID();
        UUID ineligibleOutOfRadius = UUID.randomUUID();

        registerProvider(adminToken, nearProvider, "Near Pro", 12.9720, 77.5950, 20.0, 1, "5.00", Set.of(svcId));
        registerProvider(adminToken, ineligibleOutOfRadius, "Mumbai Pro", 19.0760, 72.8777, 15.0, 5, "5.00", Set.of(svcId));

        Instant slotStart = Instant.now().plusSeconds(14400);
        Instant slotEnd = slotStart.plusSeconds(3600);
        JsonNode bk1 = createDirectBooking(customerToken, svcId, UUID.randomUUID(), slotStart, slotEnd, 12.9716, 77.5946);
        JsonNode bk2 = createDirectBooking(customerToken, svcId, UUID.randomUUID(), slotStart.plusSeconds(7200), slotEnd.plusSeconds(7200), 12.9716, 77.5946);
        UUID ord1 = UUID.fromString(bk1.get("orderId").asString());
        UUID ord2 = UUID.fromString(bk2.get("orderId").asString());

        mockMvc.perform(post("/api/v1/bookings/" + bk1.get("bookingId").asString() + "/confirm")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/bookings/" + bk2.get("bookingId").asString() + "/confirm")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());

        // Concurrent auto-assignment competing for the single maxConcurrentOrders=1 provider: strictly 1 wins, 1 hits 409!
        ExecutorService assignPool = Executors.newFixedThreadPool(2);
        CountDownLatch aReady = new CountDownLatch(2);
        CountDownLatch aGo = new CountDownLatch(1);
        try {
            Future<Integer> r1 = assignPool.submit(() -> {
                aReady.countDown();
                aGo.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(post("/api/v1/orders/" + ord1 + "/assign")
                                .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{}"))
                        .andReturn().getResponse().getStatus();
            });
            Future<Integer> r2 = assignPool.submit(() -> {
                aReady.countDown();
                aGo.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(post("/api/v1/orders/" + ord2 + "/assign")
                                .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{}"))
                        .andReturn().getResponse().getStatus();
            });
            aReady.await(5, TimeUnit.SECONDS);
            aGo.countDown();
            assertThat(List.of(r1.get(10, TimeUnit.SECONDS), r2.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(200, 409);
        } finally {
            assignPool.shutdownNow();
        }
        assertThat(providerAvailabilityRepository.findByProviderId(nearProvider).orElseThrow().getActiveAssignmentCount())
                .isEqualTo(1);

        // Identify winning order, register backupProvider, reassign -> reject -> assign -> accept -> start -> complete
        UUID winningOrder = mockMvc.perform(get("/api/v1/orders/" + ord1)
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken))
                .andReturn().getResponse().getContentAsString().contains("ASSIGNED") ? ord1 : ord2;

        registerProvider(adminToken, backupProvider, "Backup Pro", 12.9750, 77.6000, 25.0, 2, "4.80", Set.of(svcId));
        String backupToken = createToken(backupProvider, List.of("ROLE_PROVIDER"));

        MvcResult reassignRes = mockMvc.perform(post("/api/v1/orders/" + winningOrder + "/reassign")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetProviderId\":\"" + backupProvider + "\",\"reason\":\"Rebalance load\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.providerId").value(backupProvider.toString()))
                .andReturn();
        UUID reassignId = UUID.fromString(objectMapper.readTree(reassignRes.getResponse().getContentAsString())
                .at("/data/assignmentId").asString());

        assertThat(providerAvailabilityRepository.findByProviderId(nearProvider).orElseThrow().getActiveAssignmentCount())
                .isZero();
        assertThat(providerAvailabilityRepository.findByProviderId(backupProvider).orElseThrow().getActiveAssignmentCount())
                .isEqualTo(1);

        // Provider rejects assignment -> frees workload & resets order to CONFIRMED
        mockMvc.perform(post("/api/v1/orders/" + winningOrder + "/assignments/" + reassignId + "/respond")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + backupToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accepted\":false,\"notes\":\"Schedule conflict\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REJECTED"));

        assertThat(providerAvailabilityRepository.findByProviderId(backupProvider).orElseThrow().getActiveAssignmentCount())
                .isZero();

        // Re-assign explicitly to nearProvider -> idempotent repeat returns same assignmentId -> start -> complete
        String assignIdemKey = "assign-idem-" + UUID.randomUUID();
        MvcResult finalAssign1 = mockMvc.perform(post("/api/v1/orders/" + winningOrder + "/assign")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .header(SecurityConstants.HEADER_IDEMPOTENCY_KEY, assignIdemKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"providerId\":\"" + nearProvider + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        UUID finalAssignmentId = UUID.fromString(objectMapper.readTree(finalAssign1.getResponse().getContentAsString())
                .at("/data/assignmentId").asString());

        mockMvc.perform(post("/api/v1/orders/" + winningOrder + "/assign")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .header(SecurityConstants.HEADER_IDEMPOTENCY_KEY, assignIdemKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"providerId\":\"" + nearProvider + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.assignmentId").value(finalAssignmentId.toString()));

        mockMvc.perform(post("/api/v1/orders/" + winningOrder + "/assignments/" + finalAssignmentId + "/respond")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + nearProviderToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accepted\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACCEPTED"));

        mockMvc.perform(post("/api/v1/orders/" + winningOrder + "/start")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("IN_PROGRESS"));

        mockMvc.perform(post("/api/v1/orders/" + winningOrder + "/complete")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"));

        // Completing releases provider capacity cleanly and records full history
        assertThat(providerAvailabilityRepository.findByProviderId(nearProvider).orElseThrow().getActiveAssignmentCount())
                .isZero();

        mockMvc.perform(get("/api/v1/orders/" + winningOrder + "/history")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.metadata.pagination.totalElements").value(org.hamcrest.Matchers.greaterThanOrEqualTo(5)));
    }

    private UUID createCategory(String adminToken, String code, String name) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/service-categories")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"%s","name":"%s"}
                                """.formatted(code, name)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/categoryId").asString());
    }

    private UUID createService(
            String adminToken, UUID catId, String code, String name, PricingModel model,
            String base, String unit, String min, String max, String tax, String fee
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
                                  "minPrice":%s,
                                  "maxPrice":%s,
                                  "taxRatePercent":%s,
                                  "platformFeePercent":%s,
                                  "minQuantity":1,
                                  "maxQuantity":20
                                }
                                """.formatted(catId, code, name, model, base, unit, min, max, tax, fee)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/serviceId").asString());
    }

    private JsonNode createDirectBooking(
            String token, UUID svcId, UUID custId, Instant start, Instant end, double lat, double lon
    ) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/bookings")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId":"%s",
                                  "serviceId":"%s",
                                  "scheduledStartAt":"%s",
                                  "scheduledEndAt":"%s",
                                  "latitude":%s,
                                  "longitude":%s
                                }
                                """.formatted(custId, svcId, start, end, lat, lon)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("data");
    }

    private void registerProvider(
            String adminToken, UUID providerId, String name, double lat, double lon,
            double radiusKm, int maxConcurrent, String rating, Set<UUID> services
    ) throws Exception {
        String body = objectMapper.writeValueAsString(new java.util.LinkedHashMap<>() {{
            put("sourceType", ProviderSourceType.CONTRACTOR);
            put("providerCode", "PRV-" + providerId.toString().substring(0, 6));
            put("displayName", name);
            put("available", true);
            put("latitude", lat);
            put("longitude", lon);
            put("serviceRadiusKm", radiusKm);
            put("maxConcurrentOrders", maxConcurrent);
            put("rating", Double.valueOf(rating));
            put("capableServiceIds", services);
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
