package com.user.main.features.profile;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.user.main.features.contact.domain.enums.ContactChannel;
import com.user.main.features.contact.domain.enums.DigestFrequency;
import com.user.main.features.lifecycle.infrastructure.persistence.repository.OutboxEventRepository;
import com.user.main.features.profile.domain.enums.AccountLifecycleState;
import com.user.main.features.profile.domain.enums.ProfileVisibility;
import com.user.main.features.profile.infrastructure.persistence.entity.UserProfileEntity;
import com.user.main.features.profile.infrastructure.persistence.repository.JpaUserProfileRepository;
import com.user.main.infrastructure.config.AuthSecurityProperties;
import com.user.main.shared.constants.MessagingConstants;
import com.user.main.shared.constants.SecurityConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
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
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
class UserProfileAndContactIntegrationTest {

    @Autowired
    private WebApplicationContext webApplicationContext;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private AuthSecurityProperties authSecurityProperties;
    @Autowired
    private JpaUserProfileRepository profileRepository;
    @Autowired
    private OutboxEventRepository outboxEventRepository;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(SecurityMockMvcConfigurers.springSecurity())
                .build();
    }

    @Test
    void fullProfileContactPreferencesLifecycleAndCacheInvalidation() throws Exception {
        UUID userId = UUID.randomUUID();
        String email = "alice-" + userId + "@kaamio.test";
        String token = signJwt(userId, email, List.of("ROLE_CUSTOMER"));

        // 1. Create profile
        MvcResult createResult = mockMvc.perform(post("/api/v1/users")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "firstName", "Alice",
                                "lastName", "Morgan",
                                "bio", "Cloud architect",
                                "visibility", "PUBLIC"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.isError").value(false))
                .andExpect(jsonPath("$.data.userId").value(userId.toString()))
                .andExpect(jsonPath("$.data.id").doesNotExist())
                .andExpect(jsonPath("$.data.email").value(email))
                .andExpect(jsonPath("$.data.displayName").value("Alice Morgan"))
                .andExpect(jsonPath("$.data.profileCompleted").value(true))
                .andExpect(jsonPath("$.data.completionPercentage").value(65))
                .andExpect(jsonPath("$.metadata.traceId").isNotEmpty())
                .andReturn();

        long version0 = objectMapper.readTree(createResult.getResponse().getContentAsString())
                .get("data").get("version").asLong();

        // 2. Duplicate creation blocked
        mockMvc.perform(post("/api/v1/users")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "firstName", "Alice",
                                "lastName", "Morgan"
                        ))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.isError").value(true))
                .andExpect(jsonPath("$.metadata.errorCode").value("USER_PROFILE_ALREADY_EXISTS"));

        // 3. Populate profile cache on GET /me
        mockMvc.perform(get("/api/v1/users/me")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.completionPercentage").value(65));

        // 4. PATCH /me updates partial fields and invalidates cache
        mockMvc.perform(patch("/api/v1/users/me")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "displayName", "Alice M.",
                                "avatarUrl", "https://cdn.kaamio.test/alice.png",
                                "expectedVersion", version0
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.displayName").value("Alice M."))
                .andExpect(jsonPath("$.data.completionPercentage").value(70));

        // Stale version conflict rejected with 409
        mockMvc.perform(patch("/api/v1/users/me")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "bio", "Stale write",
                                "expectedVersion", version0
                        ))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.metadata.errorCode").value("USER_DATA_CONFLICT"));

        // 5. Update contact recalculates profile completion & refreshes cached profile
        mockMvc.perform(put("/api/v1/users/me/contact")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "primaryPhone", "+15551234567",
                                "secondaryEmail", "alice.backup@kaamio.test",
                                "preferredContactChannel", ContactChannel.BOTH,
                                "city", "Seattle",
                                "countryCode", "us"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.primaryPhone").value("+15551234567"))
                .andExpect(jsonPath("$.data.countryCode").value("US"));

        mockMvc.perform(get("/api/v1/users/me")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.completionPercentage").value(95));

        // 6. Preferences GET / PUT / PATCH with timezone validation
        mockMvc.perform(get("/api/v1/users/me/preferences")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.preferredLanguage").value("en"))
                .andExpect(jsonPath("$.data.timezone").value("UTC"));

        mockMvc.perform(patch("/api/v1/users/me/preferences")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "timezone", "America/Los_Angeles",
                                "currencyCode", "usd",
                                "digestFrequency", DigestFrequency.DAILY,
                                "showEmailPublicly", true
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.timezone").value("America/Los_Angeles"))
                .andExpect(jsonPath("$.data.currencyCode").value("USD"))
                .andExpect(jsonPath("$.data.digestFrequency").value("DAILY"))
                .andExpect(jsonPath("$.data.showEmailPublicly").value(true));

        // 7. Public view respects showEmailPublicly/showPhonePublicly
        UUID viewerId = UUID.randomUUID();
        String viewerToken = signJwt(viewerId, "viewer@kaamio.test", List.of("ROLE_CUSTOMER"));
        mockMvc.perform(get("/api/v1/users/{userId}/public", userId)
                        .header("Authorization", "Bearer " + viewerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.displayName").value("Alice M."))
                .andExpect(jsonPath("$.data.email").value(email))
                .andExpect(jsonPath("$.data.phone").doesNotExist());

        // 8. DELETE /me deactivates profile with 204 empty body and emits outbox event
        mockMvc.perform(delete("/api/v1/users/me")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));

        boolean hasDeactivatedEvent = outboxEventRepository.findAll().stream()
                .anyMatch(e -> userId.equals(e.getAggregateId())
                        && MessagingConstants.EVENT_USER_PROFILE_DEACTIVATED.equals(e.getEventType()));
        assertTrue(hasDeactivatedEvent);
    }

    @Test
    void enforcesOwnershipVisibilityAdminAuthorizationAndValidation() throws Exception {
        UUID aliceId = UUID.randomUUID();
        UUID bobId = UUID.randomUUID();
        UUID adminId = UUID.randomUUID();

        String aliceToken = signJwt(aliceId, "alice2-" + aliceId + "@kaamio.test", List.of("ROLE_CUSTOMER"));
        String bobToken = signJwt(bobId, "bob-" + bobId + "@kaamio.test", List.of("ROLE_CUSTOMER"));
        String adminToken = signJwt(adminId, "admin-" + adminId + "@kaamio.test", List.of("ROLE_ADMIN"));

        mockMvc.perform(post("/api/v1/users")
                        .header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "firstName", "Alice",
                                "lastName", "Private",
                                "visibility", ProfileVisibility.PRIVATE
                        ))))
                .andExpect(status().isCreated());

        // Ordinary user cannot access another user's private profile or full profile or admin listing
        mockMvc.perform(get("/api/v1/users/{userId}", aliceId)
                        .header("Authorization", "Bearer " + bobToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.metadata.errorCode").value("USER_FORBIDDEN"));

        mockMvc.perform(get("/api/v1/users/{userId}/public", aliceId)
                        .header("Authorization", "Bearer " + bobToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.metadata.errorCode").value("USER_FORBIDDEN"));

        mockMvc.perform(get("/api/v1/users")
                        .header("Authorization", "Bearer " + bobToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.metadata.errorCode").value("USER_FORBIDDEN"));

        // Arbitrary X-User-Id header without valid JWT is rejected
        mockMvc.perform(get("/api/v1/users/me")
                        .header("X-User-Id", aliceId.toString()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.metadata.errorCode").value("USER_UNAUTHORIZED"));

        // Admin & INTERNAL_SERVICE can read profile & paginated filtered listing
        mockMvc.perform(get("/api/v1/users/{userId}", aliceId)
                        .header(SecurityConstants.HEADER_INTERNAL_SECRET, authSecurityProperties.getSecurity().getInternalServiceSecret()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.userId").value(aliceId.toString()));

        mockMvc.perform(get("/api/v1/users")
                        .param("search", "Alice")
                        .param("profileStatus", "ACTIVE")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isError").value(false))
                .andExpect(jsonPath("$.metadata.pagination.totalElements").isNumber());

        // Admin cannot activate profile if Auth account is SUSPENDED
        UserProfileEntity aliceEntity = profileRepository.findByAuthUserId(aliceId).orElseThrow();
        aliceEntity.setAccountStatus(AccountLifecycleState.SUSPENDED);
        profileRepository.saveAndFlush(aliceEntity);

        mockMvc.perform(post("/api/v1/users/{userId}/deactivate", aliceId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/users/{userId}/activate", aliceId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.metadata.errorCode").value("USER_INVALID_PROFILE_STATE"));

        // Validation errors populate metadata.validationErrors cleanly
        mockMvc.perform(put("/api/v1/users/me/contact")
                        .header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "primaryPhone", "invalid-phone",
                                "secondaryEmail", "bad-email",
                                "preferredContactChannel", "EMAIL",
                                "countryCode", "USA"
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.metadata.errorCode").value("USER_VALIDATION_ERROR"))
                .andExpect(jsonPath("$.metadata.validationErrors.primaryPhone").isNotEmpty())
                .andExpect(jsonPath("$.metadata.validationErrors.secondaryEmail").isNotEmpty())
                .andExpect(jsonPath("$.metadata.validationErrors.countryCode").isNotEmpty());
    }

    @Test
    void concurrentDuplicateCreationAndConcurrentProfileUpdatesAreSafe() throws Exception {
        UUID userId = UUID.randomUUID();
        String token = signJwt(userId, "concurrent-" + userId + "@kaamio.test", List.of("ROLE_CUSTOMER"));
        String createPayload = objectMapper.writeValueAsString(Map.of(
                "firstName", "Race",
                "lastName", "User"
        ));

        int threads = 4;
        CountDownLatch createGate = new CountDownLatch(1);
        AtomicInteger createdCount = new AtomicInteger(0);
        AtomicInteger conflictCount = new AtomicInteger(0);

        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Future<?>> futures = new java.util.ArrayList<>(threads);
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    createGate.await();
                    MvcResult res = mockMvc.perform(post("/api/v1/users")
                                    .header("Authorization", "Bearer " + token)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(createPayload))
                            .andReturn();
                    if (res.getResponse().getStatus() == 201) {
                        createdCount.incrementAndGet();
                    } else if (res.getResponse().getStatus() == 409) {
                        conflictCount.incrementAndGet();
                    }
                    return null;
                }));
            }
            createGate.countDown();
            for (Future<?> f : futures) {
                f.get();
            }
        }

        assertEquals(1, createdCount.get());
        assertEquals(threads - 1, conflictCount.get());

        // Concurrent updates supplying the same expectedVersion allow only 1 winner
        MvcResult getRes = mockMvc.perform(get("/api/v1/users/me")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode data = objectMapper.readTree(getRes.getResponse().getContentAsString()).get("data");
        long currentVersion = data.get("version").asLong();

        CountDownLatch updateGate = new CountDownLatch(1);
        AtomicInteger updateWins = new AtomicInteger(0);
        AtomicInteger updateConflicts = new AtomicInteger(0);

        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Future<?>> futures = new java.util.ArrayList<>(threads);
            for (int i = 0; i < threads; i++) {
                final int idx = i;
                futures.add(pool.submit(() -> {
                    updateGate.await();
                    MvcResult res = mockMvc.perform(put("/api/v1/users/me")
                                    .header("Authorization", "Bearer " + token)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(objectMapper.writeValueAsString(Map.of(
                                            "firstName", "Race",
                                            "lastName", "User" + idx,
                                            "displayName", "Race User " + idx,
                                            "visibility", "PUBLIC",
                                            "expectedVersion", currentVersion
                                    ))))
                            .andReturn();
                    if (res.getResponse().getStatus() == 200) {
                        updateWins.incrementAndGet();
                    } else if (res.getResponse().getStatus() == 409) {
                        updateConflicts.incrementAndGet();
                    }
                    return null;
                }));
            }
            updateGate.countDown();
            for (Future<?> f : futures) {
                f.get();
            }
        }

        assertEquals(1, updateWins.get());
        assertEquals(threads - 1, updateConflicts.get());
    }

    private String signJwt(UUID userId, String email, List<String> roles) throws Exception {
        Instant now = Instant.now();
        JWTClaimsSet set = new JWTClaimsSet.Builder()
                .subject(userId.toString())
                .issuer(authSecurityProperties.getJwt().getIssuer())
                .jwtID(UUID.randomUUID().toString())
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(900)))
                .claim("iatMs", now.toEpochMilli())
                .claim("email", email)
                .claim("roles", roles)
                .build();
        SignedJWT signed = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), set);
        signed.sign(new MACSigner(authSecurityProperties.getJwt().getSecret().getBytes(StandardCharsets.UTF_8)));
        return signed.serialize();
    }
}
