package com.notification.main;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.notification.main.features.notification.domain.enums.NotificationCategory;
import com.notification.main.features.notification.domain.enums.NotificationChannel;
import com.notification.main.features.notification.domain.enums.RecipientType;
import com.notification.main.infrastructure.config.AuthSecurityProperties;
import com.notification.main.infrastructure.security.JwtTokenService;
import com.notification.main.infrastructure.security.ProductionSecurityValidator;
import com.notification.main.shared.constants.SecurityConstants;
import com.notification.main.shared.exception.ErrorCode;
import com.notification.main.shared.exception.TokenException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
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
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
class Phase9ProductionReadinessTest {

    private static final Logger log = LoggerFactory.getLogger(Phase9ProductionReadinessTest.class);

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private ObjectMapper objectMapper;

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
    }

    @Test
    void productionSecurityValidatorAndHs256AlgorithmPinningEnforced() throws Exception {
        MockEnvironment prodEnv = new MockEnvironment();
        prodEnv.setActiveProfiles("prod");

        AuthSecurityProperties devProps = new AuthSecurityProperties();
        devProps.getJwt().setSecret("kaamio-dev-super-secret-jwt-signing-key-minimum-64-characters-long-2026!");
        devProps.getSecurity().setInternalServiceSecret("prod-internal-service-secret-minimum-32-chars");
        assertThatThrownBy(() -> new ProductionSecurityValidator(prodEnv, devProps).afterPropertiesSet())
                .isInstanceOf(IllegalStateException.class);

        AuthSecurityProperties valid = new AuthSecurityProperties();
        String strongSecret = "prod-vault-managed-signing-key-with-64-bytes-entropy-9876543210!";
        valid.getJwt().setSecret(strongSecret);
        valid.getJwt().setIssuer("kaamio-auth-service");
        valid.getSecurity().setInternalServiceSecret("prod-internal-service-secret-minimum-32-chars");
        assertThatCode(() -> new ProductionSecurityValidator(prodEnv, valid).afterPropertiesSet())
                .doesNotThrowAnyException();

        Instant now = Instant.parse("2026-12-09T10:00:00Z");
        JwtTokenService tokenService = new JwtTokenService(valid, Clock.fixed(now, ZoneOffset.UTC));
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(UUID.randomUUID().toString())
                .issuer("kaamio-auth-service")
                .jwtID(UUID.randomUUID().toString())
                .issueTime(Date.from(now.minusSeconds(10)))
                .expirationTime(Date.from(now.plusSeconds(300)))
                .claim("roles", List.of("ROLE_ADMIN"))
                .build();
        SignedJWT hs384 = new SignedJWT(new JWSHeader(JWSAlgorithm.HS384), claims);
        hs384.sign(new MACSigner(strongSecret.getBytes(StandardCharsets.UTF_8)));

        assertThatThrownBy(() -> tokenService.parseAndValidate(hs384.serialize()))
                .isInstanceOf(TokenException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.TOKEN_INVALID);
    }

    @Test
    void enforcesNegativeErrorContractsAuthorizationAndConcurrentIdempotentSubmission() throws Exception {
        UUID userA = UUID.randomUUID();
        UUID userB = UUID.randomUUID();
        String userAToken = createHs256Token(userA, List.of("ROLE_USER"));
        String adminToken = createHs256Token(UUID.randomUUID(), List.of("ROLE_ADMIN"));

        mockMvc.perform(get("/api/v1/notifications/not-a-uuid")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.isError").value(true))
                .andExpect(jsonPath("$.metadata.errorCode").value("NOTIFICATION_INVALID_REQUEST"));

        mockMvc.perform(delete("/api/v1/notifications")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.isError").value(true))
                .andExpect(jsonPath("$.metadata.errorCode").value("METHOD_NOT_ALLOWED"));

        mockMvc.perform(get("/api/v1/notifications/nonexistent/route/test")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.isError").value(true))
                .andExpect(jsonPath("$.metadata.errorCode").value("RESOURCE_NOT_FOUND"));

        // Non-admin user cannot inspect another user's preferences
        mockMvc.perform(get("/api/v1/notification-preferences/users/" + userB)
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + userAToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.metadata.errorCode").value("NOTIFICATION_FORBIDDEN"));

        // Concurrent POST /api/v1/notifications with same Idempotency-Key creates only one notification ID
        String idemKey = "idem-race-" + UUID.randomUUID();
        String payload = objectMapper.writeValueAsString(Map.of(
                "recipientUserId", userA.toString(),
                "recipientType", RecipientType.USER.name(),
                "destination", "conc-" + userA + "@example.com",
                "channel", NotificationChannel.EMAIL.name(),
                "category", NotificationCategory.TRANSACTIONAL.name(),
                "mandatory", true,
                "subject", "Concurrency Check",
                "body", "Single notification creation guaranteed"
        ));

        int threads = 6;
        CountDownLatch gate = new CountDownLatch(1);
        Set<String> returnedIds = Collections.synchronizedSet(new HashSet<>());
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Future<?>> futures = new ArrayList<>(threads);
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    gate.await(5, TimeUnit.SECONDS);
                    MvcResult res = mockMvc.perform(post("/api/v1/notifications")
                                    .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                                    .header(SecurityConstants.HEADER_IDEMPOTENCY_KEY, idemKey)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(payload))
                            .andReturn();
                    assertThat(res.getResponse().getStatus()).isEqualTo(201);
                    String nid = objectMapper.readTree(res.getResponse().getContentAsString())
                            .at("/data/notificationId").asString();
                    returnedIds.add(nid);
                    return null;
                }));
            }
            gate.countDown();
            for (Future<?> f : futures) {
                f.get(15, TimeUnit.SECONDS);
            }
        }
        assertThat(returnedIds).hasSize(1);
    }

    @Test
    void warmInProcessMockMvcBenchmarkMeasuresNotificationListingPerformance() throws Exception {
        UUID userId = UUID.randomUUID();
        String userToken = createHs256Token(userId, List.of("ROLE_USER"));

        for (int i = 0; i < 10; i++) {
            mockMvc.perform(get("/api/v1/notifications?page=0&size=20")
                            .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + userToken))
                    .andExpect(status().isOk());
        }

        int iterations = 100;
        long[] nanos = new long[iterations];
        long totalStart = System.nanoTime();
        for (int i = 0; i < iterations; i++) {
            long start = System.nanoTime();
            mockMvc.perform(get("/api/v1/notifications?page=0&size=20")
                            .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + userToken))
                    .andExpect(status().isOk());
            nanos[i] = System.nanoTime() - start;
        }
        long totalNanos = System.nanoTime() - totalStart;
        Arrays.sort(nanos);
        double avgMs = (totalNanos / 1_000_000.0) / iterations;
        double p50Ms = nanos[(int) (iterations * 0.50)] / 1_000_000.0;
        double p95Ms = nanos[(int) (iterations * 0.95)] / 1_000_000.0;
        double p99Ms = nanos[Math.min(iterations - 1, (int) (iterations * 0.99))] / 1_000_000.0;
        double rps = iterations / (totalNanos / 1_000_000_000.0);

        log.info("BENCHMARK Notification-Service GET /api/v1/notifications (H2+MockMvc, n={}): rps={}, avg={}ms, p50={}ms, p95={}ms, p99={}ms, errors=0",
                iterations, String.format("%.1f", rps), String.format("%.2f", avgMs),
                String.format("%.2f", p50Ms), String.format("%.2f", p95Ms), String.format("%.2f", p99Ms));

        assertThat(p95Ms).isLessThan(1000.0);
    }

    private String createHs256Token(UUID userId, List<String> roles) throws Exception {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(userId.toString())
                .issuer(jwtIssuer)
                .jwtID(UUID.randomUUID().toString())
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(300)))
                .claim("iatMs", now.toEpochMilli())
                .claim("email", "bench-notif@kaamio.test")
                .claim("roles", roles)
                .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        jwt.sign(new MACSigner(jwtSecret.getBytes(StandardCharsets.UTF_8)));
        return jwt.serialize();
    }
}
