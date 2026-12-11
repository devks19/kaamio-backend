package com.auth.main.features.authentication;

import com.auth.main.features.authentication.domain.enums.AccountStatus;
import com.auth.main.features.authentication.infrastructure.persistence.entity.AuthUserEntity;
import com.auth.main.features.authentication.infrastructure.persistence.repository.JpaAuthUserRepository;
import com.auth.main.features.rbac.infrastructure.persistence.entity.RoleEntity;
import com.auth.main.features.rbac.infrastructure.persistence.entity.UserRoleEntity;
import com.auth.main.features.rbac.infrastructure.persistence.repository.JpaRoleRepository;
import com.auth.main.features.rbac.infrastructure.persistence.repository.JpaUserRoleRepository;
import com.auth.main.infrastructure.config.AuthProperties;
import com.auth.main.infrastructure.security.JwtTokenService;
import com.auth.main.infrastructure.security.ProductionSecurityValidator;
import com.auth.main.shared.constants.SecurityConstants;
import com.auth.main.shared.exception.ErrorCode;
import com.auth.main.shared.exception.TokenException;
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
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.crypto.password.PasswordEncoder;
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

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

    @Autowired
    private JpaAuthUserRepository userRepository;

    @Autowired
    private JpaRoleRepository roleRepository;

    @Autowired
    private JpaUserRoleRepository userRoleRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(SecurityMockMvcConfigurers.springSecurity())
                .build();
    }

    @Test
    void productionSecurityValidatorEnforcesNonDevSecretsInProd() {
        MockEnvironment prodEnv = new MockEnvironment();
        prodEnv.setActiveProfiles("prod");

        AuthProperties devProps = new AuthProperties();
        devProps.getJwt().setSecret("kaamio-dev-super-secret-jwt-signing-key-minimum-64-characters-long-2026!");
        devProps.getSecurity().setInternalServiceSecret("prod-internal-service-secret-minimum-32-chars");
        assertThatThrownBy(() -> new ProductionSecurityValidator(prodEnv, devProps).afterPropertiesSet())
                .isInstanceOf(IllegalStateException.class);

        AuthProperties devInternalProps = new AuthProperties();
        devInternalProps.getJwt().setSecret("prod-vault-managed-signing-key-with-64-bytes-entropy-9876543210!");
        devInternalProps.getSecurity().setInternalServiceSecret("kaamio-internal-service-shared-secret-2026");
        assertThatThrownBy(() -> new ProductionSecurityValidator(prodEnv, devInternalProps).afterPropertiesSet())
                .isInstanceOf(IllegalStateException.class);

        AuthProperties validProps = new AuthProperties();
        validProps.getJwt().setSecret("prod-vault-managed-signing-key-with-64-bytes-entropy-9876543210!");
        validProps.getSecurity().setInternalServiceSecret("prod-internal-service-secret-minimum-32-chars");
        assertThatCode(() -> new ProductionSecurityValidator(prodEnv, validProps).afterPropertiesSet())
                .doesNotThrowAnyException();
    }

    @Test
    void jwtTokenServiceRejectsNonHs256Algorithms() throws Exception {
        Instant now = Instant.parse("2026-12-09T10:00:00Z");
        String secret = "prod-vault-managed-signing-key-with-64-bytes-entropy-9876543210!";

        AuthProperties props = new AuthProperties();
        props.getJwt().setIssuer("kaamio-auth-service");
        props.getJwt().setSecret(secret);
        JwtTokenService service = new JwtTokenService(props, Clock.fixed(now, ZoneOffset.UTC));

        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(UUID.randomUUID().toString())
                .issuer("kaamio-auth-service")
                .jwtID(UUID.randomUUID().toString())
                .issueTime(Date.from(now.minusSeconds(10)))
                .expirationTime(Date.from(now.plusSeconds(300)))
                .claim("roles", List.of("ROLE_USER"))
                .build();

        SignedJWT hs384 = new SignedJWT(new JWSHeader(JWSAlgorithm.HS384), claims);
        hs384.sign(new MACSigner(secret.getBytes(StandardCharsets.UTF_8)));

        assertThatThrownBy(() -> service.parseAndValidate(hs384.serialize()))
                .isInstanceOf(TokenException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.TOKEN_INVALID);
    }

    @Test
    void handlesInvalidUuidWrongMethodUnsupportedMediaTypeAndMissingEndpointWithoutLeaking500() throws Exception {
        String adminToken = createSuperAdminAndLogin();

        mockMvc.perform(get("/api/v1/accounts/not-a-valid-uuid")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.isError").value(true))
                .andExpect(jsonPath("$.metadata.errorCode").value("AUTH_INVALID_REQUEST"));

        mockMvc.perform(delete("/api/v1/rbac/roles")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.isError").value(true))
                .andExpect(jsonPath("$.metadata.errorCode").value("METHOD_NOT_ALLOWED"));

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("plain-body"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.isError").value(true))
                .andExpect(jsonPath("$.metadata.errorCode").value("UNSUPPORTED_MEDIA_TYPE"));

        mockMvc.perform(get("/api/v1/auth/does-not-exist")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.isError").value(true))
                .andExpect(jsonPath("$.metadata.errorCode").value("RESOURCE_NOT_FOUND"));
    }

    @Test
    void concurrentDuplicateRegistrationWithSameEmailPermitsOnlyOneCreation() throws Exception {
        String email = "race-" + UUID.randomUUID() + "@kaamio.test";
        String body = objectMapper.writeValueAsString(Map.of(
                "email", email,
                "password", "Str0ng!Password1",
                "accountType", "CUSTOMER"
        ));

        int threads = 6;
        CountDownLatch gate = new CountDownLatch(1);
        AtomicInteger createdCount = new AtomicInteger(0);
        AtomicInteger conflictCount = new AtomicInteger(0);
        AtomicInteger unexpectedCount = new AtomicInteger(0);

        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Future<?>> futures = new ArrayList<>(threads);
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    gate.await();
                    MvcResult result = mockMvc.perform(post("/api/v1/auth/register")
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(body))
                            .andReturn();
                    int sc = result.getResponse().getStatus();
                    if (sc == 201) {
                        createdCount.incrementAndGet();
                    } else if (sc == 409) {
                        conflictCount.incrementAndGet();
                    } else {
                        unexpectedCount.incrementAndGet();
                    }
                    return null;
                }));
            }
            gate.countDown();
            for (Future<?> future : futures) {
                future.get(15, TimeUnit.SECONDS);
            }
        }

        assertThat(unexpectedCount.get()).isZero();
        assertThat(createdCount.get()).isEqualTo(1);
        assertThat(conflictCount.get()).isEqualTo(threads - 1);
        assertThat(userRepository.existsByEmailIgnoreCase(email)).isTrue();
    }

    @Test
    void warmInProcessMockMvcBenchmarkMeasuresLatencyAndZeroErrors() throws Exception {
        String adminToken = createSuperAdminAndLogin();

        for (int i = 0; i < 10; i++) {
            mockMvc.perform(get("/api/v1/rbac/roles")
                            .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken))
                    .andExpect(status().isOk());
        }

        int iterations = 100;
        long[] nanos = new long[iterations];
        long totalStart = System.nanoTime();
        for (int i = 0; i < iterations; i++) {
            long start = System.nanoTime();
            mockMvc.perform(get("/api/v1/rbac/roles")
                            .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken))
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

        log.info("BENCHMARK Auth-Service GET /api/v1/rbac/roles (H2+MockMvc, n={}): rps={}, avg={}ms, p50={}ms, p95={}ms, p99={}ms, errors=0",
                iterations, String.format("%.1f", rps), String.format("%.2f", avgMs),
                String.format("%.2f", p50Ms), String.format("%.2f", p95Ms), String.format("%.2f", p99Ms));

        assertThat(p95Ms).isLessThan(1000.0);
    }

    private String createSuperAdminAndLogin() throws Exception {
        Instant now = Instant.now();
        String email = "phase9-admin-" + UUID.randomUUID() + "@kaamio.test";
        String password = "Str0ng!Password2026";

        AuthUserEntity user = new AuthUserEntity();
        user.setId(UUID.randomUUID());
        user.setEmail(email);
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setStatus(AccountStatus.ACTIVE);
        user.setEmailVerified(true);
        user.setEmailVerifiedAt(now);
        user.setPasswordChangedAt(now);
        user.setCreatedAt(now);
        user.setUpdatedAt(now);
        userRepository.saveAndFlush(user);

        RoleEntity role = roleRepository.findByNameIgnoreCase(SecurityConstants.ROLE_SUPER_ADMIN).orElseThrow();
        UserRoleEntity ur = new UserRoleEntity();
        ur.setId(new UserRoleEntity.UserRoleId(user.getId(), role.getId()));
        ur.setAssignedBy(user.getId());
        ur.setAssignedAt(now);
        userRoleRepository.saveAndFlush(ur);

        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", email, "password", password))))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode root = objectMapper.readTree(res.getResponse().getContentAsString());
        return root.get("data").get("accessToken").asString();
    }
}
