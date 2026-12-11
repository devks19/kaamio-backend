package com.user.main.features.profile;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.user.main.infrastructure.config.AuthSecurityProperties;
import com.user.main.infrastructure.security.JwtTokenService;
import com.user.main.infrastructure.security.ProductionSecurityValidator;
import com.user.main.shared.constants.SecurityConstants;
import com.user.main.shared.exception.ErrorCode;
import com.user.main.shared.exception.TokenException;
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
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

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
                .claim("roles", List.of("ROLE_USER"))
                .build();
        SignedJWT hs384 = new SignedJWT(new JWSHeader(JWSAlgorithm.HS384), claims);
        hs384.sign(new MACSigner(strongSecret.getBytes(StandardCharsets.UTF_8)));

        assertThatThrownBy(() -> tokenService.parseAndValidate(hs384.serialize()))
                .isInstanceOf(TokenException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.TOKEN_INVALID);
    }

    @Test
    void enforcesNegativeErrorHandlingAndCrossUserIsolation() throws Exception {
        UUID userA = UUID.randomUUID();
        UUID userB = UUID.randomUUID();
        String tokenA = createHs256Token(userA, "a-" + userA + "@kaamio.test", List.of("ROLE_CUSTOMER"));

        mockMvc.perform(get("/api/v1/users/invalid-uuid")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.isError").value(true))
                .andExpect(jsonPath("$.metadata.errorCode").value("USER_INVALID_REQUEST"));

        mockMvc.perform(delete("/api/v1/users/me/preferences")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.isError").value(true))
                .andExpect(jsonPath("$.metadata.errorCode").value("METHOD_NOT_ALLOWED"));

        mockMvc.perform(get("/api/v1/users/nonexistent/route/check")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.isError").value(true))
                .andExpect(jsonPath("$.metadata.errorCode").value("RESOURCE_NOT_FOUND"));

        mockMvc.perform(get("/api/v1/users/" + userB)
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.isError").value(true))
                .andExpect(jsonPath("$.metadata.errorCode").value("USER_FORBIDDEN"));
    }

    @Test
    void warmInProcessMockMvcBenchmarkMeasuresProfileReadThroughput() throws Exception {
        UUID userId = UUID.randomUUID();
        String token = createHs256Token(userId, "bench-" + userId + "@kaamio.test", List.of("ROLE_CUSTOMER"));

        mockMvc.perform(post("/api/v1/users")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "firstName", "Bench",
                                "lastName", "User",
                                "visibility", "PUBLIC"
                        ))))
                .andExpect(status().isCreated());

        for (int i = 0; i < 10; i++) {
            mockMvc.perform(get("/api/v1/users/me")
                            .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + token))
                    .andExpect(status().isOk());
        }

        int iterations = 100;
        long[] nanos = new long[iterations];
        long totalStart = System.nanoTime();
        for (int i = 0; i < iterations; i++) {
            long start = System.nanoTime();
            mockMvc.perform(get("/api/v1/users/me")
                            .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + token))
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

        log.info("BENCHMARK User-Service GET /api/v1/users/me (H2+MockMvc, n={}): rps={}, avg={}ms, p50={}ms, p95={}ms, p99={}ms, errors=0",
                iterations, String.format("%.1f", rps), String.format("%.2f", avgMs),
                String.format("%.2f", p50Ms), String.format("%.2f", p95Ms), String.format("%.2f", p99Ms));

        assertThat(p95Ms).isLessThan(1000.0);
    }

    private String createHs256Token(UUID userId, String email, List<String> roles) throws Exception {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(userId.toString())
                .issuer(jwtIssuer)
                .jwtID(UUID.randomUUID().toString())
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(300)))
                .claim("iatMs", now.toEpochMilli())
                .claim("email", email)
                .claim("roles", roles)
                .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        jwt.sign(new MACSigner(jwtSecret.getBytes(StandardCharsets.UTF_8)));
        return jwt.serialize();
    }
}
