package com.customer.main;

import com.customer.main.features.customer.domain.enums.AccountLifecycleState;
import com.customer.main.features.customer.domain.enums.CustomerStatus;
import com.customer.main.features.customer.domain.enums.CustomerType;
import com.customer.main.features.customer.infrastructure.persistence.entity.CustomerEntity;
import com.customer.main.features.customer.infrastructure.persistence.repository.JpaCustomerRepository;
import com.customer.main.features.lifecycle.application.service.CustomerLifecycleEventHandlerService;
import com.customer.main.features.lifecycle.infrastructure.persistence.repository.OutboxEventRepository;
import com.customer.main.infrastructure.cache.TwoLevelCacheService;
import com.customer.main.infrastructure.security.AuthzSnapshotService;
import com.customer.main.shared.constants.CacheConstants;
import com.customer.main.shared.constants.MessagingConstants;
import com.customer.main.shared.constants.SecurityConstants;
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
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
class CustomerLifecycleAndAccountIntegrationTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JpaCustomerRepository customerRepository;

    @Autowired
    private CustomerLifecycleEventHandlerService lifecycleEventHandler;

    @Autowired
    private TwoLevelCacheService cacheService;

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
    void enforcesAuthRbacOwnershipAndValidationContract() throws Exception {
        mockMvc.perform(get("/api/v1/customers"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.isError").value(true))
                .andExpect(jsonPath("$.metadata.errorCode").value("CUSTOMER_UNAUTHORIZED"));

        UUID userA = UUID.randomUUID();
        String userAToken = createToken(userA, List.of("ROLE_USER"));
        String userBToken = createToken(UUID.randomUUID(), List.of("ROLE_USER"));
        String adminToken = createToken(UUID.randomUUID(), List.of("ROLE_ADMIN"));

        // Non-privileged user cannot create a GUEST customer or specify someone else's authUserId
        mockMvc.perform(post("/api/v1/customers")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + userAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerType":"GUEST","fullName":"Sneaky Guest"}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.metadata.errorCode").value("CUSTOMER_FORBIDDEN"));

        mockMvc.perform(post("/api/v1/customers")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + userAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"authUserId":"%s","customerType":"INDIVIDUAL","fullName":"Spoofed Owner"}
                                """.formatted(UUID.randomUUID())))
                .andExpect(status().isForbidden());

        // Self-registration succeeds for userA
        String unique = UUID.randomUUID().toString().substring(0, 8);
        JsonNode created = createCustomerViaApi(userAToken, null, CustomerType.INDIVIDUAL,
                "Ananya Verma", null, "ananya-" + unique + "@kaamio.test", "+919876500001", null);
        UUID customerId = UUID.fromString(created.get("customerId").asString());

        // User B cannot view or modify User A's customer record
        mockMvc.perform(get("/api/v1/customers/" + customerId)
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + userBToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(patch("/api/v1/customers/" + customerId + "/status")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + userAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"SUSPENDED\"}"))
                .andExpect(status().isForbidden());

        // Admin validation error envelope check
        mockMvc.perform(post("/api/v1/customers")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.isError").value(true))
                .andExpect(jsonPath("$.metadata.errorCode").value("CUSTOMER_VALIDATION_ERROR"))
                .andExpect(jsonPath("$.metadata.validationErrors.fullName").isNotEmpty());
    }

    @Test
    void handlesGuestCreationSearchCacheEvictionOptimisticLockAndStatusHistory() throws Exception {
        String adminToken = createToken(UUID.randomUUID(), List.of("ROLE_ADMIN"));
        String unique = UUID.randomUUID().toString().substring(0, 8);
        String email = "guest-" + unique + "@kaamio.test";

        // Admin creates guest customer (no authUserId)
        JsonNode guest = createCustomerViaApi(adminToken, null, CustomerType.GUEST,
                "Guest Shopper", null, email, "+919900112233", CustomerStatus.PROSPECT);
        UUID guestId = UUID.fromString(guest.get("customerId").asString());
        String guestCode = guest.get("customerCode").asString();
        long version = guest.get("version").asLong();

        assertThat(guestCode).startsWith("CUST-");
        assertThat(guest.get("accountStatus").asString()).isEqualTo("UNLINKED");
        assertThat(guest.get("authUserId").isNull()).isTrue();

        // Duplicate email conflict
        mockMvc.perform(post("/api/v1/customers")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerType":"INDIVIDUAL","fullName":"Dup Email","email":"%s"}
                                """.formatted(email)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.metadata.errorCode").value("CUSTOMER_ALREADY_EXISTS"));

        // Lookup by code & warm summary cache
        mockMvc.perform(get("/api/v1/customers/code/" + guestCode)
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.customerId").value(guestId.toString()));

        mockMvc.perform(get("/api/v1/customers/" + guestId + "/summary")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fullName").value("Guest Shopper"));

        // Patch updates profile & evicts summary cache
        mockMvc.perform(patch("/api/v1/customers/" + guestId)
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fullName":"Guest Upgraded Name","preferredLanguage":"hi","marketingOptIn":true,"version":%d}
                                """.formatted(version)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fullName").value("Guest Upgraded Name"));

        mockMvc.perform(get("/api/v1/customers/" + guestId + "/summary")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fullName").value("Guest Upgraded Name"));

        // Stale version conflict
        mockMvc.perform(patch("/api/v1/customers/" + guestId)
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fullName":"Stale Write","version":%d}
                                """.formatted(version)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.metadata.errorCode").value("CUSTOMER_DATA_CONFLICT"));

        // Search filter unlinked + search term
        mockMvc.perform(get("/api/v1/customers")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .param("linked", "false")
                        .param("search", "Guest Upgraded Name"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].customerId").value(guestId.toString()))
                .andExpect(jsonPath("$.metadata.pagination.totalElements").value(1));

        // Status transitions PROSPECT -> ACTIVE -> INACTIVE -> reject INACTIVE -> SUSPENDED
        mockMvc.perform(patch("/api/v1/customers/" + guestId + "/status")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACTIVE\",\"reason\":\"Verified order\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));

        mockMvc.perform(patch("/api/v1/customers/" + guestId + "/status")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"INACTIVE\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(patch("/api/v1/customers/" + guestId + "/status")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"SUSPENDED\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.metadata.errorCode").value("CUSTOMER_INVALID_STATE"));

        mockMvc.perform(get("/api/v1/customers/" + guestId + "/history")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.metadata.pagination.totalElements").value(4));
    }

    @Test
    void handlesAccountLinkingMultiCustomerSelectionAndIdempotentLifecycleSync() throws Exception {
        String adminToken = createToken(UUID.randomUUID(), List.of("ROLE_ADMIN"));
        UUID ownerAuthId = UUID.randomUUID();
        String ownerToken = createToken(ownerAuthId, List.of("ROLE_USER"));
        String otherToken = createToken(UUID.randomUUID(), List.of("ROLE_USER"));
        String sfx = UUID.randomUUID().toString().substring(0, 8);

        // 1. Create guest customer and link to ownerAuthId -> upgrades GUEST to INDIVIDUAL
        JsonNode guest = createCustomerViaApi(adminToken, null, CustomerType.GUEST,
                "Personal Profile", null, "p-" + sfx + "@kaamio.test", null, CustomerStatus.ACTIVE);
        UUID cust1 = UUID.fromString(guest.get("customerId").asString());

        mockMvc.perform(post("/api/v1/customers/" + cust1 + "/link-account")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"authUserId":"%s","primaryForAccount":true,"reason":"User claimed profile"}
                                """.formatted(ownerAuthId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.authUserId").value(ownerAuthId.toString()))
                .andExpect(jsonPath("$.data.customerType").value("INDIVIDUAL"))
                .andExpect(jsonPath("$.data.primaryForAccount").value(true));

        // Attempting to link cust1 to a DIFFERENT account fails 409 ACCOUNT_ALREADY_LINKED
        mockMvc.perform(post("/api/v1/customers/" + cust1 + "/link-account")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"authUserId":"%s"}
                                """.formatted(UUID.randomUUID())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.metadata.errorCode").value("CUSTOMER_ACCOUNT_ALREADY_LINKED"));

        // 2. Link a second BUSINESS customer to the SAME ownerAuthId
        JsonNode business = createCustomerViaApi(adminToken, ownerAuthId, CustomerType.BUSINESS,
                "Rao Enterprises", "Rao Logistics Pvt Ltd", "biz-" + sfx + "@kaamio.test", null, CustomerStatus.ACTIVE);
        UUID cust2 = UUID.fromString(business.get("customerId").asString());

        // /me without selector returns primary (cust1); with ?customerId=cust2 returns cust2; /me/profiles lists both
        mockMvc.perform(get("/api/v1/customers/me")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.customerId").value(cust1.toString()));

        mockMvc.perform(get("/api/v1/customers/me")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + ownerToken)
                        .param("customerId", cust2.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.customerId").value(cust2.toString()));

        mockMvc.perform(get("/api/v1/customers/me/profiles")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2));

        // Another user cannot select owner's customer via /me?customerId=
        mockMvc.perform(get("/api/v1/customers/me")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + otherToken)
                        .param("customerId", cust2.toString()))
                .andExpect(status().isForbidden());

        // 3. RabbitMQ lifecycle sync: AccountStatusChanged -> updates BOTH linked profiles, leaves customer business status ACTIVE
        cacheService.put(
                CacheConstants.AUTHZ_PREFIX + ownerAuthId,
                new AuthzSnapshotService.AuthzSnapshot(true, Set.of("ROLE_USER"), Set.of("customer:read")),
                Duration.ofMinutes(5),
                0
        );

        Instant t2 = Instant.parse("2026-12-09T10:15:00Z");
        Instant t1Older = Instant.parse("2026-12-09T10:05:00Z");
        String eventId = "cust-evt-" + UUID.randomUUID();

        boolean first = lifecycleEventHandler.processEvent(
                eventId,
                MessagingConstants.EVENT_ACCOUNT_STATUS_CHANGED,
                1,
                "trace-cust-1",
                t2,
                """
                        {"userId":"%s","previousStatus":"ACTIVE","newStatus":"SUSPENDED","reason":"Risk review","occurredAt":"%s"}
                        """.formatted(ownerAuthId, t2)
        );
        assertThat(first).isTrue();

        CustomerEntity updated1 = customerRepository.findById(cust1).orElseThrow();
        CustomerEntity updated2 = customerRepository.findById(cust2).orElseThrow();
        assertThat(updated1.getAccountStatus()).isEqualTo(AccountLifecycleState.SUSPENDED);
        assertThat(updated2.getAccountStatus()).isEqualTo(AccountLifecycleState.SUSPENDED);
        assertThat(updated1.getStatus()).isEqualTo(CustomerStatus.ACTIVE);
        assertThat(updated2.getStatus()).isEqualTo(CustomerStatus.ACTIVE);
        assertThat(cacheService.getIfPresent(CacheConstants.AUTHZ_PREFIX + ownerAuthId, AuthzSnapshotService.AuthzSnapshot.class)).isNull();

        // Duplicate delivery ignored cleanly
        boolean duplicate = lifecycleEventHandler.processEvent(
                eventId,
                MessagingConstants.EVENT_ACCOUNT_STATUS_CHANGED,
                1,
                "trace-cust-1",
                t2,
                """
                        {"userId":"%s","previousStatus":"ACTIVE","newStatus":"SUSPENDED","occurredAt":"%s"}
                        """.formatted(ownerAuthId, t2)
        );
        assertThat(duplicate).isFalse();

        // Stale out-of-order ACTIVE event must NOT regress newer SUSPENDED state
        lifecycleEventHandler.processEvent(
                "cust-evt-" + UUID.randomUUID(),
                MessagingConstants.EVENT_ACCOUNT_STATUS_CHANGED,
                1,
                "trace-cust-2",
                t1Older,
                """
                        {"userId":"%s","previousStatus":"PENDING_VERIFICATION","newStatus":"ACTIVE","occurredAt":"%s"}
                        """.formatted(ownerAuthId, t1Older)
        );
        assertThat(customerRepository.findById(cust1).orElseThrow().getAccountStatus())
                .isEqualTo(AccountLifecycleState.SUSPENDED);

        // 4. Unlinking primary (cust1) automatically promotes cust2 to primaryForAccount=true
        mockMvc.perform(delete("/api/v1/customers/" + cust1 + "/link-account")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accountStatus").value("UNLINKED"))
                .andExpect(jsonPath("$.data.primaryForAccount").value(false));

        assertThat(customerRepository.findById(cust2).orElseThrow().isPrimaryForAccount()).isTrue();
        assertThat(outboxEventRepository.findAll())
                .anyMatch(evt -> cust1.equals(evt.getAggregateId())
                        && MessagingConstants.EVENT_CUSTOMER_ACCOUNT_LINKED.equals(evt.getEventType()));
    }

    @Test
    void generatesUniqueCustomerCodesUnderConcurrentCreation() throws Exception {
        String adminToken = createToken(UUID.randomUUID(), List.of("ROLE_ADMIN"));
        int threads = 6;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<String>> futures = new ArrayList<>();

        try {
            for (int i = 0; i < threads; i++) {
                final int idx = i;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await(5, TimeUnit.SECONDS);
                    String unique = UUID.randomUUID().toString().substring(0, 8);
                    JsonNode res = createCustomerViaApi(
                            adminToken,
                            null,
                            CustomerType.GUEST,
                            "Concurrent Customer " + idx,
                            null,
                            "conc-" + idx + "-" + unique + "@kaamio.test",
                            null,
                            CustomerStatus.ACTIVE
                    );
                    return res.get("customerCode").asString();
                }));
            }
            ready.await(5, TimeUnit.SECONDS);
            go.countDown();

            Set<String> codes = new HashSet<>();
            for (Future<String> f : futures) {
                codes.add(f.get(10, TimeUnit.SECONDS));
            }
            assertThat(codes).hasSize(threads);
        } finally {
            pool.shutdownNow();
        }
    }

    private JsonNode createCustomerViaApi(
            String token,
            UUID authUserId,
            CustomerType type,
            String fullName,
            String companyName,
            String email,
            String phone,
            CustomerStatus status
    ) throws Exception {
        Map<String, Object> payload = new LinkedHashMap<>();
        if (authUserId != null) payload.put("authUserId", authUserId);
        payload.put("customerType", type);
        payload.put("fullName", fullName);
        if (companyName != null) payload.put("companyName", companyName);
        if (email != null) payload.put("email", email);
        if (phone != null) payload.put("phoneNumber", phone);
        if (status != null) payload.put("status", status);

        MvcResult result = mockMvc.perform(post("/api/v1/customers")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("data");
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
