package com.customer.main;

import com.customer.main.features.customer.application.port.out.AuthAccountPort;
import com.customer.main.features.customer.application.port.out.UserProfilePort;
import com.customer.main.features.customer.application.service.CustomerService;
import com.customer.main.features.customer.infrastructure.client.ExternalCustomerDirectoryAdapter;
import com.customer.main.features.lifecycle.infrastructure.persistence.entity.OutboxEventEntity;
import com.customer.main.features.lifecycle.infrastructure.persistence.repository.OutboxEventRepository;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "app.customer.clients.enabled=true")
@ActiveProfiles("test")
class Phase82CrossServiceCustomerIntegrationTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @MockitoBean
    private ExternalCustomerDirectoryAdapter mockDirectory;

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
        when(mockDirectory.fetchAuthorities(any())).thenReturn(null);
    }

    @Test
    void verifiesRemoteAuthAccountOutsideDbTxAndEmitsAlignedCustomerOutboxContracts() throws Exception {
        String adminToken = createToken(UUID.randomUUID(), List.of("ROLE_ADMIN"));
        UUID authUserId = UUID.randomUUID();
        String suffix = UUID.randomUUID().toString().substring(0, 6);
        String email = "cust-p82-" + suffix + "@kaamio.test";

        // Step 1: Create Guest customer (no Auth call required), trace ID propagates into outbox correlationId
        MvcResult createRes = mockMvc.perform(post("/api/v1/customers")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .header("X-Trace-Id", "trace-cust-create-82")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerType":"GUEST",
                                  "fullName":"Guest Customer %s",
                                  "email":"%s",
                                  "phoneNumber":"+919876543211"
                                }
                                """.formatted(suffix, email)))
                .andExpect(status().isCreated())
                .andReturn();
        UUID customerId = UUID.fromString(objectMapper.readTree(createRes.getResponse().getContentAsString())
                .at("/data/customerId").asString());

        // Step 2: Link customer to Auth & User account; verify Feign calls execute OUTSIDE DB transaction
        AtomicBoolean accountLookupSawTx = new AtomicBoolean(true);
        AtomicBoolean profileLookupSawTx = new AtomicBoolean(true);
        when(mockDirectory.findAccount(authUserId)).thenAnswer(inv -> {
            accountLookupSawTx.set(TransactionSynchronizationManager.isActualTransactionActive());
            return new AuthAccountPort.AuthAccountSnapshot(authUserId, email, "ACTIVE", true);
        });
        when(mockDirectory.findProfile(authUserId)).thenAnswer(inv -> {
            profileLookupSawTx.set(TransactionSynchronizationManager.isActualTransactionActive());
            return new UserProfilePort.UserProfileSnapshot(authUserId, email, "Guest Customer " + suffix, "ACTIVE");
        });

        mockMvc.perform(post("/api/v1/customers/" + customerId + "/link-account")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .header("X-Trace-Id", "trace-cust-link-82")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"authUserId":"%s","primaryForAccount":true,"reason":"Verified onboarding"}
                                """.formatted(authUserId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.customerType").value("INDIVIDUAL"))
                .andExpect(jsonPath("$.data.authUserId").value(authUserId.toString()));

        assertThat(accountLookupSawTx.get()).isFalse();
        assertThat(profileLookupSawTx.get()).isFalse();

        List<OutboxEventEntity> events = outboxEventRepository.findAll().stream()
                .filter(e -> customerId.equals(e.getAggregateId()))
                .toList();

        OutboxEventEntity createdEvt = events.stream()
                .filter(e -> MessagingConstants.EVENT_CUSTOMER_CREATED.equals(e.getEventType()))
                .findFirst().orElseThrow();
        JsonNode createdPayload = objectMapper.readTree(createdEvt.getPayload());
        assertThat(createdPayload.get("email").asString()).isEqualTo(email);
        assertThat(createdPayload.get("fullName").asString()).isEqualTo("Guest Customer " + suffix);

        OutboxEventEntity linkedEvt = events.stream()
                .filter(e -> MessagingConstants.EVENT_CUSTOMER_ACCOUNT_LINKED.equals(e.getEventType()))
                .findFirst().orElseThrow();
        JsonNode linkedPayload = objectMapper.readTree(linkedEvt.getPayload());
        assertThat(linkedPayload.get("authUserId").asString()).isEqualTo(authUserId.toString());
        assertThat(linkedPayload.get("email").asString()).isEqualTo(email);
    }

    private String createToken(UUID userId, List<String> roles) throws Exception {
        Instant now = Instant.now();
        JWTClaimsSet claimsSet = new JWTClaimsSet.Builder()
                .subject(userId.toString())
                .issuer(jwtIssuer)
                .jwtID(UUID.randomUUID().toString())
                .issueTime(Date.from(now))
                .claim("iatMs", now.toEpochMilli())
                .claim("email", "admin@kaamio.test")
                .claim("roles", roles)
                .expirationTime(Date.from(now.plusSeconds(600)))
                .build();

        SignedJWT signed = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claimsSet);
        signed.sign(new MACSigner(jwtSecret.getBytes(StandardCharsets.UTF_8)));
        return signed.serialize();
    }
}
