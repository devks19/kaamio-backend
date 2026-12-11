package com.gateway.main;

import com.gateway.main.infrastructure.config.GatewayProperties;
import com.gateway.main.infrastructure.security.JwtTokenException;
import com.gateway.main.infrastructure.security.JwtVerificationService;
import com.gateway.main.infrastructure.security.ProductionSecurityValidator;
import com.gateway.main.infrastructure.security.ReactiveTokenRevocationService;
import com.gateway.main.shared.exception.ErrorCode;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@ActiveProfiles("test")
class Phase9SecurityAndProductionReadinessTest {

    @Autowired
    private ApplicationContext context;

    @Value("${app.gateway.jwt.secret}")
    private String jwtSecret;

    @Value("${app.gateway.jwt.issuer}")
    private String jwtIssuer;

    @MockitoBean
    private ReactiveTokenRevocationService revocationService;

    private WebTestClient webTestClient;

    @BeforeEach
    void setUp() {
        this.webTestClient = WebTestClient.bindToApplicationContext(context)
                .configureClient()
                .baseUrl("http://api.kaamio.test:8080")
                .responseTimeout(Duration.ofSeconds(10))
                .build();
        when(revocationService.isTokenRevoked(any())).thenReturn(Mono.just(false));
    }

    @Test
    void rejectsNonHs256AlgorithmsAndUnsignedPlainJwtTokens() throws Exception {
        Instant fixedNow = Instant.parse("2026-12-09T10:00:00Z");
        Clock clock = Clock.fixed(fixedNow, ZoneOffset.UTC);
        String strongSecret = "prod-externalized-jwt-secret-key-minimum-64-characters-long-2026!";

        GatewayProperties props = new GatewayProperties();
        props.getJwt().setIssuer("kaamio-auth-service");
        props.getJwt().setSecret(strongSecret);
        JwtVerificationService service = new JwtVerificationService(props, clock);

        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(UUID.randomUUID().toString())
                .issuer("kaamio-auth-service")
                .jwtID(UUID.randomUUID().toString())
                .issueTime(Date.from(fixedNow.minusSeconds(10)))
                .expirationTime(Date.from(fixedNow.plusSeconds(300)))
                .claim("roles", List.of("ROLE_CUSTOMER"))
                .build();

        SignedJWT hs384Token = new SignedJWT(new JWSHeader(JWSAlgorithm.HS384), claims);
        hs384Token.sign(new MACSigner(strongSecret.getBytes(StandardCharsets.UTF_8)));

        assertThatThrownBy(() -> service.verifyAndParse(hs384Token.serialize()))
                .isInstanceOf(JwtTokenException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.TOKEN_INVALID);

        PlainJWT unsigned = new PlainJWT(claims);
        assertThatThrownBy(() -> service.verifyAndParse(unsigned.serialize()))
                .isInstanceOf(JwtTokenException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.TOKEN_INVALID);
    }

    @Test
    void productionSecurityValidatorBlocksPlaceholderAndMissingSecretsInProdProfile() {
        MockEnvironment prodEnv = new MockEnvironment().withProperty("dummy", "1");
        prodEnv.setActiveProfiles("prod");

        GatewayProperties unsafe = new GatewayProperties();
        unsafe.getJwt().setSecret("kaamio-dev-super-secret-jwt-signing-key-minimum-64-characters-long-2026!");
        unsafe.getCors().setAllowedOrigins(List.of("https://app.kaamio.com"));
        ProductionSecurityValidator devSecretValidator = new ProductionSecurityValidator(prodEnv, unsafe);
        assertThatThrownBy(devSecretValidator::afterPropertiesSet).isInstanceOf(IllegalStateException.class);

        GatewayProperties shortSecret = new GatewayProperties();
        shortSecret.getJwt().setSecret("too-short-secret");
        shortSecret.getCors().setAllowedOrigins(List.of("https://app.kaamio.com"));
        assertThatThrownBy(() -> new ProductionSecurityValidator(prodEnv, shortSecret).afterPropertiesSet())
                .isInstanceOf(IllegalStateException.class);

        GatewayProperties valid = new GatewayProperties();
        valid.getJwt().setSecret("prod-vault-managed-signing-key-with-64-bytes-entropy-9876543210!");
        valid.getCors().setAllowedOrigins(List.of("https://app.kaamio.com"));
        assertThatCode(() -> new ProductionSecurityValidator(prodEnv, valid).afterPropertiesSet())
                .doesNotThrowAnyException();
    }

    @Test
    void setsSecurityResponseHeadersReturns404ForUnknownRouteAndRejectsDisallowedCorsOrigin() throws Exception {
        String validToken = createHs256Token(UUID.randomUUID(), List.of("ROLE_USER"));

        // Unknown route with valid auth -> standardized 404 JSON + security headers
        webTestClient.get()
                .uri("/api/v1/unknown-service/resource")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + validToken)
                .exchange()
                .expectStatus().isNotFound()
                .expectHeader().valueEquals("X-Content-Type-Options", "nosniff")
                .expectHeader().valueEquals("X-Frame-Options", "DENY")
                .expectHeader().valueEquals("Referrer-Policy", "no-referrer")
                .expectBody()
                .jsonPath("$.isError").isEqualTo(true)
                .jsonPath("$.metadata.errorCode").isEqualTo("GATEWAY_ROUTE_NOT_FOUND");

        // Disallowed origin preflight must never reflect Access-Control-Allow-Origin
        webTestClient.options()
                .uri("/api/v1/core/services")
                .header(HttpHeaders.ORIGIN, "https://attacker.example")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                .exchange()
                .expectStatus().isForbidden()
                .expectHeader().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN);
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
                .claim("roles", roles)
                .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        jwt.sign(new MACSigner(jwtSecret.getBytes(StandardCharsets.UTF_8)));
        return jwt.serialize();
    }
}
