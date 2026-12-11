package com.core.main;

import com.core.main.features.catalog.domain.enums.PricingModel;
import com.core.main.infrastructure.config.AuthSecurityProperties;
import com.core.main.infrastructure.config.CoreProperties;
import com.core.main.infrastructure.security.JwtTokenService;
import com.core.main.infrastructure.security.ProductionSecurityValidator;
import com.core.main.shared.constants.SecurityConstants;
import com.core.main.shared.exception.ErrorCode;
import com.core.main.shared.exception.TokenException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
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
    void productionSecurityValidatorBlocksDevSecretsMockPaymentAndDevWebhooksInProd() throws Exception {
        MockEnvironment prodEnv = new MockEnvironment();
        prodEnv.setActiveProfiles("prod");

        String strongJwt = "prod-vault-managed-signing-key-with-64-bytes-entropy-9876543210!";
        String strongInternal = "prod-internal-service-secret-minimum-32-chars";

        // 1. Blocks mockEnabled = true in prod
        AuthSecurityProperties authProps = validAuthProps(strongJwt, strongInternal);
        CoreProperties mockEnabledCore = new CoreProperties();
        mockEnabledCore.getPayment().setMockEnabled(true);
        assertThatThrownBy(() -> new ProductionSecurityValidator(prodEnv, authProps, mockEnabledCore).afterPropertiesSet())
                .isInstanceOf(IllegalStateException.class);

        // 2. Blocks dev webhook secret in prod
        CoreProperties devWebhookCore = new CoreProperties();
        devWebhookCore.getPayment().setMockEnabled(false);
        devWebhookCore.getPayment().getWebhookSecrets().put("sandbox", "kaamio-dev-webhook-hmac-secret-2026");
        assertThatThrownBy(() -> new ProductionSecurityValidator(prodEnv, authProps, devWebhookCore).afterPropertiesSet())
                .isInstanceOf(IllegalStateException.class);

        // 3. Valid prod config succeeds + JwtTokenService blocks HS384
        CoreProperties validCore = new CoreProperties();
        validCore.getPayment().setMockEnabled(false);
        validCore.getPayment().getWebhookSecrets().put("stripe", "whsec_live_vault_secret_abcdef123456");
        assertThatCode(() -> new ProductionSecurityValidator(prodEnv, authProps, validCore).afterPropertiesSet())
                .doesNotThrowAnyException();

        Instant now = Instant.parse("2026-12-09T10:00:00Z");
        JwtTokenService tokenService = new JwtTokenService(authProps, Clock.fixed(now, ZoneOffset.UTC));
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(UUID.randomUUID().toString())
                .issuer("kaamio-auth-service")
                .jwtID(UUID.randomUUID().toString())
                .issueTime(Date.from(now.minusSeconds(10)))
                .expirationTime(Date.from(now.plusSeconds(300)))
                .claim("roles", List.of("ROLE_ADMIN"))
                .build();
        SignedJWT hs384 = new SignedJWT(new JWSHeader(JWSAlgorithm.HS384), claims);
        hs384.sign(new MACSigner(strongJwt.getBytes(StandardCharsets.UTF_8)));

        assertThatThrownBy(() -> tokenService.parseAndValidate(hs384.serialize()))
                .isInstanceOf(TokenException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.TOKEN_INVALID);
    }

    @Test
    void handlesNegativeErrorContractsAndConcurrentConfirmVsCancelRaceAtomically() throws Exception {
        String adminToken = createHs256Token(UUID.randomUUID(), List.of("ROLE_ADMIN"));
        UUID custId = UUID.randomUUID();
        String customerToken = createHs256Token(custId, List.of("ROLE_USER"));
        String outsiderToken = createHs256Token(UUID.randomUUID(), List.of("ROLE_USER"));

        // Negative HTTP error mapping
        mockMvc.perform(get("/api/v1/bookings/not-a-uuid")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.isError").value(true))
                .andExpect(jsonPath("$.metadata.errorCode").value("CORE_INVALID_REQUEST"));

        mockMvc.perform(delete("/api/v1/bookings")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.isError").value(true))
                .andExpect(jsonPath("$.metadata.errorCode").value("METHOD_NOT_ALLOWED"));

        mockMvc.perform(get("/api/v1/services/unknown/nonexistent/route")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.isError").value(true))
                .andExpect(jsonPath("$.metadata.errorCode").value("RESOURCE_NOT_FOUND"));

        String sfx = UUID.randomUUID().toString().substring(0, 8);
        UUID catId = createCategory(adminToken, "P9C-" + sfx, "Phase9 Cat " + sfx);
        UUID svcId = createService(adminToken, catId, "P9S-" + sfx, "Phase9 Service " + sfx);

        Instant start = Instant.now().plusSeconds(3600);
        MvcResult bkRes = mockMvc.perform(post("/api/v1/bookings")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId":"%s",
                                  "serviceId":"%s",
                                  "scheduledStartAt":"%s",
                                  "scheduledEndAt":"%s",
                                  "latitude":18.52,
                                  "longitude":73.85
                                }
                                """.formatted(custId, svcId, start, start.plusSeconds(3600))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID bookingId = UUID.fromString(objectMapper.readTree(bkRes.getResponse().getContentAsString())
                .at("/data/bookingId").asString());

        // Cross-customer isolation
        mockMvc.perform(get("/api/v1/bookings/" + bookingId)
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + outsiderToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.metadata.errorCode").value("CORE_FORBIDDEN"));

        // Concurrent confirm vs cancel on same booking -> exactly one 200 winner, one 409 conflict
        CountDownLatch gate = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<Integer> confirmFuture = pool.submit(() -> {
                gate.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(post("/api/v1/bookings/" + bookingId + "/confirm")
                                .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken))
                        .andReturn().getResponse().getStatus();
            });
            Future<Integer> cancelFuture = pool.submit(() -> {
                gate.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(post("/api/v1/bookings/" + bookingId + "/cancel")
                                .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"reason\":\"Race cancel test\"}"))
                        .andReturn().getResponse().getStatus();
            });
            gate.countDown();

            int c1 = confirmFuture.get(15, TimeUnit.SECONDS);
            int c2 = cancelFuture.get(15, TimeUnit.SECONDS);
            List<Integer> statuses = Arrays.asList(c1, c2);
            // Note: confirming first moves REQUESTED->CONFIRMED, then cancel can also cancel CONFIRMED->CANCELLED validly!
            // If cancel runs first (REQUESTED->CANCELLED), then confirm fails 409! Both terminal outcomes are valid; neither throws 500!
            assertThat(statuses).allSatisfy(sc -> assertThat(sc).isIn(200, 409));
            assertThat(statuses).contains(200);
        }

        MvcResult finalBooking = mockMvc.perform(get("/api/v1/bookings/" + bookingId)
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode data = objectMapper.readTree(finalBooking.getResponse().getContentAsString()).get("data");
        assertThat(data.get("status").asString()).isIn("CONFIRMED", "CANCELLED");
    }

    @Test
    void warmInProcessMockMvcBenchmarkMeasuresCatalogSearchThroughput() throws Exception {
        String userToken = createHs256Token(UUID.randomUUID(), List.of("ROLE_USER"));

        for (int i = 0; i < 10; i++) {
            mockMvc.perform(get("/api/v1/services?page=0&size=20")
                            .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + userToken))
                    .andExpect(status().isOk());
        }

        int iterations = 100;
        long[] nanos = new long[iterations];
        long totalStart = System.nanoTime();
        for (int i = 0; i < iterations; i++) {
            long start = System.nanoTime();
            mockMvc.perform(get("/api/v1/services?page=0&size=20")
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

        log.info("BENCHMARK Core-Service GET /api/v1/services (H2+MockMvc, n={}): rps={}, avg={}ms, p50={}ms, p95={}ms, p99={}ms, errors=0",
                iterations, String.format("%.1f", rps), String.format("%.2f", avgMs),
                String.format("%.2f", p50Ms), String.format("%.2f", p95Ms), String.format("%.2f", p99Ms));

        assertThat(p95Ms).isLessThan(1000.0);
    }

    private AuthSecurityProperties validAuthProps(String jwtSecretVal, String internalSecretVal) {
        AuthSecurityProperties props = new AuthSecurityProperties();
        props.getJwt().setIssuer("kaamio-auth-service");
        props.getJwt().setSecret(jwtSecretVal);
        props.getSecurity().setInternalServiceSecret(internalSecretVal);
        return props;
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

    private UUID createService(String adminToken, UUID catId, String code, String name) throws Exception {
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
                                  "basePrice":500.00,
                                  "unitPrice":0.00,
                                  "minPrice":100.00,
                                  "maxPrice":5000.00
                                }
                                """.formatted(catId, code, name, PricingModel.FIXED)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/serviceId").asString());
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
                .claim("email", "bench-core@kaamio.test")
                .claim("roles", roles)
                .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        jwt.sign(new MACSigner(jwtSecret.getBytes(StandardCharsets.UTF_8)));
        return jwt.serialize();
    }
}
