package com.auth.main.features.authentication;

import com.auth.main.features.lifecycle.application.port.out.NotificationDispatchPort;
import com.auth.main.features.authentication.infrastructure.persistence.repository.JpaAuthUserRepository;
import com.auth.main.features.authentication.infrastructure.persistence.repository.JpaRefreshTokenRepository;
import com.auth.main.features.lifecycle.domain.enums.VerificationTokenType;
import com.auth.main.features.lifecycle.infrastructure.persistence.entity.VerificationTokenEntity;
import com.auth.main.features.lifecycle.infrastructure.persistence.repository.JpaVerificationTokenRepository;
import com.auth.main.infrastructure.messaging.OutboxEventRepository;
import com.auth.main.shared.constants.MessagingConstants;
import com.auth.main.shared.utility.HashUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
class AuthIntegrationTest {

    @Autowired
    private WebApplicationContext webApplicationContext;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private CapturingNotificationAdapter notificationCapture;
    @Autowired
    private JpaAuthUserRepository userRepository;
    @Autowired
    private JpaRefreshTokenRepository refreshTokenRepository;
    @Autowired
    private JpaVerificationTokenRepository verificationTokenRepository;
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
    void fullRegistrationVerificationLoginRefreshRotationReuseDetectionAndLogoutFlow() throws Exception {
        String email = "alice-" + UUID.randomUUID() + "@kaamio.test";
        String password = "Str0ng!Password1";

        // 1. Register
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email,
                                "password", password,
                                "accountType", "CUSTOMER"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.isError").value(false))
                .andExpect(jsonPath("$.data.email").value(email))
                .andExpect(jsonPath("$.data.status").value("PENDING_VERIFICATION"))
                .andExpect(jsonPath("$.data.emailVerified").value(false))
                .andExpect(jsonPath("$.metadata.traceId").isNotEmpty());

        // 2. Unverified account cannot login
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email,
                                "password", password
                        ))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.isError").value(true))
                .andExpect(jsonPath("$.metadata.errorCode").value("AUTH_ACCOUNT_NOT_VERIFIED"));

        // 3. Resend verification invalidates old token and issues new token
        String firstToken = notificationCapture.verificationTokens.get(email);
        assertNotNull(firstToken);

        mockMvc.perform(post("/api/v1/auth/resend-verification")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", email))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isError").value(false));

        String secondToken = notificationCapture.verificationTokens.get(email);
        assertNotEquals(firstToken, secondToken);

        // Old verification token must be rejected
        mockMvc.perform(post("/api/v1/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("token", firstToken))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.metadata.errorCode").value("AUTH_TOKEN_REVOKED"));

        // 4. Verify email with latest token
        mockMvc.perform(post("/api/v1/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("token", secondToken))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.emailVerified").value(true));

        // Single-use token cannot be reused
        mockMvc.perform(post("/api/v1/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("token", secondToken))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.metadata.errorCode").value("AUTH_TOKEN_REVOKED"));

        // 5. Login
        MvcResult loginResult = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email,
                                "password", password
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isError").value(false))
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.data.refreshToken").isNotEmpty())
                .andExpect(jsonPath("$.data.user.roles[0]").value("ROLE_CUSTOMER"))
                .andReturn();

        JsonNode loginData = objectMapper.readTree(loginResult.getResponse().getContentAsString()).get("data");
        String accessToken1 = loginData.get("accessToken").asString();
        String refreshToken1 = loginData.get("refreshToken").asString();

        // 6. Access /me with JWT
        mockMvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer " + accessToken1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.email").value(email));

        // 7. Refresh token rotation
        MvcResult refreshResult = mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", refreshToken1))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.refreshToken").isNotEmpty())
                .andReturn();

        JsonNode refreshData = objectMapper.readTree(refreshResult.getResponse().getContentAsString()).get("data");
        String accessToken2 = refreshData.get("accessToken").asString();
        String refreshToken2 = refreshData.get("refreshToken").asString();
        assertNotEquals(refreshToken1, refreshToken2);

        // 8. Refresh token reuse detection revokes entire token family and user's active access tokens
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", refreshToken1))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.isError").value(true))
                .andExpect(jsonPath("$.metadata.errorCode").value("AUTH_TOKEN_REUSE_DETECTED"));

        // Even the rotated refreshToken2 must now be revoked
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", refreshToken2))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.metadata.errorCode").value("AUTH_TOKEN_REVOKED"));

        // Access token issued prior to reuse detection must also be rejected
        mockMvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer " + accessToken2))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.metadata.errorCode").value("AUTH_TOKEN_REVOKED"));
    }

    @Test
    void bruteForceLoginLocksAccountAndPasswordResetUnlocksAndRevokesSessions() throws Exception {
        String email = "bob-" + UUID.randomUUID() + "@kaamio.test";
        String initialPassword = "Initial!Pass2026";
        String resetPassword = "Reset!Pass2026";

        registerAndVerify(email, initialPassword);

        // 5 failed attempts trigger lockout
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/api/v1/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of(
                                    "email", email,
                                    "password", "Wrong!Pass123"
                            ))))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.metadata.errorCode").value("AUTH_INVALID_CREDENTIALS"));
        }

        // 6th attempt even with right password returns 423 LOCKED
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email,
                                "password", initialPassword
                        ))))
                .andExpect(status().isLocked())
                .andExpect(jsonPath("$.metadata.errorCode").value("AUTH_ACCOUNT_LOCKED"));

        // Forgot password & reset password clears lockout
        mockMvc.perform(post("/api/v1/auth/password/forgot")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", email))))
                .andExpect(status().isOk());

        String resetToken = notificationCapture.resetTokens.get(email);
        assertNotNull(resetToken);

        mockMvc.perform(post("/api/v1/auth/password/reset")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "token", resetToken,
                                "newPassword", resetPassword
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isError").value(false));

        // Login succeeds with new password
        MvcResult loginResult = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email,
                                "password", resetPassword
                        ))))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode loginData = objectMapper.readTree(loginResult.getResponse().getContentAsString()).get("data");
        String accessToken = loginData.get("accessToken").asString();
        String refreshToken = loginData.get("refreshToken").asString();

        // Logout blacklists JTI and revokes refresh token
        mockMvc.perform(post("/api/v1/auth/logout")
                        .header("Authorization", "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", refreshToken))))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.metadata.errorCode").value("AUTH_TOKEN_REVOKED"));
    }

    @Test
    void concurrentRefreshTokenRotationAllowsAtMostOneWinnerAndRevokesFamily() throws Exception {
        String email = "race-" + UUID.randomUUID() + "@kaamio.test";
        String password = "Race!Pass2026";
        registerAndVerify(email, password);

        MvcResult loginResult = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email,
                                "password", password
                        ))))
                .andExpect(status().isOk())
                .andReturn();

        String refreshToken = objectMapper.readTree(loginResult.getResponse().getContentAsString())
                .get("data").get("refreshToken").asString();

        int threads = 4;
        CountDownLatch gate = new CountDownLatch(1);
        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger failureCount = new AtomicInteger(0);

        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            java.util.List<Future<?>> futures = new java.util.ArrayList<>(threads);
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    gate.await();
                    MvcResult res = mockMvc.perform(post("/api/v1/auth/refresh")
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(objectMapper.writeValueAsString(Map.of("refreshToken", refreshToken))))
                            .andReturn();
                    if (res.getResponse().getStatus() == 200) {
                        successCount.incrementAndGet();
                    } else {
                        failureCount.incrementAndGet();
                    }
                    return null;
                }));
            }
            gate.countDown();
            for (Future<?> future : futures) {
                future.get();
            }
        }

        assertEquals(1, successCount.get());
        assertEquals(threads - 1, failureCount.get());
    }

    @Test
    void concurrentDuplicateRegistrationAllowsOnlyOneSuccessAndEmitsAccountRegisteredOutbox() throws Exception {
        String email = "dup-" + UUID.randomUUID() + "@kaamio.test";
        String payload = objectMapper.writeValueAsString(Map.of(
                "email", email,
                "password", "Dup!Pass2026",
                "accountType", "CUSTOMER"
        ));

        int threads = 4;
        CountDownLatch gate = new CountDownLatch(1);
        AtomicInteger created = new AtomicInteger(0);
        AtomicInteger conflicts = new AtomicInteger(0);

        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            java.util.List<Future<?>> futures = new java.util.ArrayList<>(threads);
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    gate.await();
                    MvcResult res = mockMvc.perform(post("/api/v1/auth/register")
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(payload))
                            .andReturn();
                    if (res.getResponse().getStatus() == 201) {
                        created.incrementAndGet();
                    } else if (res.getResponse().getStatus() == 409) {
                        conflicts.incrementAndGet();
                    }
                    return null;
                }));
            }
            gate.countDown();
            for (Future<?> future : futures) {
                future.get();
            }
        }

        assertEquals(1, created.get());
        assertEquals(threads - 1, conflicts.get());
        UUID userId = userRepository.findByEmailIgnoreCase(email).orElseThrow().getId();
        boolean hasAccountRegistered = outboxEventRepository.findAll().stream()
                .anyMatch(e -> userId.equals(e.getAggregateId())
                        && MessagingConstants.EVENT_ACCOUNT_REGISTERED.equals(e.getEventType()));
        assertEquals(true, hasAccountRegistered);
    }

    @Test
    void expiredAndConcurrentPasswordResetTokensAreHandledSafely() throws Exception {
        String email = "reset-race-" + UUID.randomUUID() + "@kaamio.test";
        registerAndVerify(email, "First!Pass2026");

        // 1. Expired reset token must be rejected
        UUID userId = userRepository.findByEmailIgnoreCase(email).orElseThrow().getId();
        String expiredRaw = "expired-reset-" + UUID.randomUUID();
        VerificationTokenEntity expired = new VerificationTokenEntity();
        expired.setId(UUID.randomUUID());
        expired.setUserId(userId);
        expired.setTokenHash(HashUtils.sha256Hex(expiredRaw));
        expired.setTokenType(VerificationTokenType.PASSWORD_RESET);
        expired.setExpiresAt(Instant.now().minusSeconds(60));
        expired.setCreatedAt(Instant.now().minusSeconds(120));
        verificationTokenRepository.saveAndFlush(expired);

        mockMvc.perform(post("/api/v1/auth/password/reset")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "token", expiredRaw,
                                "newPassword", "Second!Pass2026"
                        ))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.metadata.errorCode").value("AUTH_TOKEN_EXPIRED"));

        // 2. Concurrent reset attempts with the same valid token allow only one winner
        mockMvc.perform(post("/api/v1/auth/password/forgot")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", email))))
                .andExpect(status().isOk());

        String validResetToken = notificationCapture.resetTokens.get(email);
        assertNotNull(validResetToken);

        String resetPayload = objectMapper.writeValueAsString(Map.of(
                "token", validResetToken,
                "newPassword", "Second!Pass2026"
        ));

        int threads = 4;
        CountDownLatch gate = new CountDownLatch(1);
        AtomicInteger wins = new AtomicInteger(0);
        AtomicInteger rejections = new AtomicInteger(0);

        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            java.util.List<Future<?>> futures = new java.util.ArrayList<>(threads);
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    gate.await();
                    MvcResult res = mockMvc.perform(post("/api/v1/auth/password/reset")
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(resetPayload))
                            .andReturn();
                    if (res.getResponse().getStatus() == 200) {
                        wins.incrementAndGet();
                    } else if (res.getResponse().getStatus() == 401) {
                        rejections.incrementAndGet();
                    }
                    return null;
                }));
            }
            gate.countDown();
            for (Future<?> future : futures) {
                future.get();
            }
        }

        assertEquals(1, wins.get());
        assertEquals(threads - 1, rejections.get());
    }

    @Test
    void validationErrorFollowsStandardApiResponseEnvelope() throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"not-an-email\",\"password\":\"short\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.isError").value(true))
                .andExpect(jsonPath("$.data").doesNotExist())
                .andExpect(jsonPath("$.metadata.errorCode").value("AUTH_VALIDATION_ERROR"))
                .andExpect(jsonPath("$.metadata.validationErrors.email").isNotEmpty())
                .andExpect(jsonPath("$.metadata.validationErrors.password").isNotEmpty())
                .andExpect(jsonPath("$.metadata.path").value("/api/v1/auth/register"));
    }

    private void registerAndVerify(String email, String password) throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email,
                                "password", password,
                                "accountType", "CUSTOMER"
                        ))))
                .andExpect(status().isCreated());

        String token = notificationCapture.verificationTokens.get(email);
        assertNotNull(token);

        mockMvc.perform(post("/api/v1/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("token", token))))
                .andExpect(status().isOk());
    }

    @TestConfiguration
    static class NotificationCaptureConfig {
        @Bean
        @Primary
        CapturingNotificationAdapter capturingNotificationAdapter() {
            return new CapturingNotificationAdapter();
        }
    }

    static class CapturingNotificationAdapter implements NotificationDispatchPort {
        final ConcurrentHashMap<String, String> verificationTokens = new ConcurrentHashMap<>();
        final ConcurrentHashMap<String, String> resetTokens = new ConcurrentHashMap<>();

        @Override
        public void dispatchEmailVerification(UUID userId, String email, String rawToken, Instant expiresAt) {
            verificationTokens.put(email, rawToken);
        }

        @Override
        public void dispatchPasswordReset(UUID userId, String email, String rawToken, Instant expiresAt) {
            resetTokens.put(email, rawToken);
        }
    }
}
