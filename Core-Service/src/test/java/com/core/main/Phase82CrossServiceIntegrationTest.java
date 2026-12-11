package com.core.main;

import com.core.main.features.assignment.domain.enums.ProviderSourceType;
import com.core.main.features.assignment.infrastructure.persistence.repository.JpaProviderAvailabilityRepository;
import com.core.main.features.catalog.domain.enums.PricingModel;
import com.core.main.features.lifecycle.application.service.CoreLifecycleEventHandlerService;
import com.core.main.features.lifecycle.infrastructure.persistence.entity.OutboxEventEntity;
import com.core.main.features.lifecycle.infrastructure.persistence.repository.OutboxEventRepository;
import com.core.main.infrastructure.client.ExternalDirectoryAdapter;
import com.core.main.infrastructure.client.ExternalDirectoryPort;
import com.core.main.infrastructure.observability.TraceIdFilter;
import com.core.main.shared.constants.MessagingConstants;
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
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "app.core.clients.enabled=true")
@ActiveProfiles("test")
class Phase82CrossServiceIntegrationTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private JpaProviderAvailabilityRepository providerRepository;

    @Autowired
    private CoreLifecycleEventHandlerService lifecycleEventHandler;

    @Autowired
    private TraceIdFilter traceIdFilter;

    @MockitoBean
    private ExternalDirectoryAdapter mockDirectory;

    @Value("${app.auth.jwt.secret}")
    private String jwtSecret;

    @Value("${app.auth.jwt.issuer}")
    private String jwtIssuer;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .addFilters(traceIdFilter)
                .apply(SecurityMockMvcConfigurers.springSecurity())
                .build();
        when(mockDirectory.fetchAuthorities(any())).thenReturn(null);
    }

    @Test
    void verifiesBookingAssignmentReassignOutsideTxOutboxContractsAndConcurrentIdempotency() throws Exception {
        String adminToken = createToken(UUID.randomUUID(), List.of("ROLE_ADMIN"));
        UUID customerAuthUserId = UUID.randomUUID();
        String customerToken = createToken(customerAuthUserId, List.of("ROLE_USER"));
        UUID customerId = UUID.randomUUID();
        UUID addressId = UUID.randomUUID();
        UUID providerIdA = UUID.randomUUID();
        String providerTokenA = createToken(providerIdA, List.of("ROLE_USER"));
        UUID providerIdB = UUID.randomUUID();

        AtomicBoolean customerLookupInTx = new AtomicBoolean(true);
        AtomicBoolean providerLookupInTx = new AtomicBoolean(true);

        when(mockDirectory.verifyCustomerAndAddress(eq(customerId), eq(addressId))).thenAnswer(inv -> {
            customerLookupInTx.set(TransactionSynchronizationManager.isActualTransactionActive());
            return new ExternalDirectoryPort.CustomerSnapshot(customerId, customerAuthUserId, "ACTIVE", 28.6139, 77.2090);
        });
        when(mockDirectory.verifyEmployeeProvider(eq(providerIdA))).thenAnswer(inv -> {
            providerLookupInTx.set(TransactionSynchronizationManager.isActualTransactionActive());
            return new ExternalDirectoryPort.ProviderEmployeeSnapshot(providerIdA, "EMP-A82", "Provider A", "ACTIVE", "ACTIVE");
        });
        when(mockDirectory.verifyEmployeeProvider(eq(providerIdB))).thenAnswer(inv -> {
            providerLookupInTx.set(TransactionSynchronizationManager.isActualTransactionActive());
            return new ExternalDirectoryPort.ProviderEmployeeSnapshot(providerIdB, "EMP-B82", "Provider B", "ACTIVE", "ACTIVE");
        });

        String sfx = UUID.randomUUID().toString().substring(0, 6);
        UUID catId = createCategory(adminToken, "P82C_" + sfx, "Plumbing " + sfx);
        UUID svcId = createService(adminToken, catId, "P82S_" + sfx, "Pipe Repair " + sfx);
        registerProvider(adminToken, providerIdA, "EMP-A82", "Provider A", svcId);
        registerProvider(adminToken, providerIdB, "EMP-B82", "Provider B", svcId);

        assertThat(providerLookupInTx.get()).isFalse();

        // Concurrent duplicate booking submissions with identical Idempotency-Key must produce 1 booking/order
        Instant startAt = Instant.now().plusSeconds(3600);
        Instant endAt = startAt.plusSeconds(3600);
        String bookingIdemKey = "bk-idem-" + UUID.randomUUID();
        String bookingPayload = """
                {
                  "customerId":"%s",
                  "addressId":"%s",
                  "serviceId":"%s",
                  "scheduledStartAt":"%s",
                  "scheduledEndAt":"%s"
                }
                """.formatted(customerId, addressId, svcId, startAt, endAt);

        CountDownLatch gate = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(3);
        List<Callable<String>> tasks = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            tasks.add(() -> {
                gate.await();
                MvcResult res = mockMvc.perform(post("/api/v1/bookings")
                                .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + customerToken)
                                .header(SecurityConstants.HEADER_IDEMPOTENCY_KEY, bookingIdemKey)
                                .header(SecurityConstants.HEADER_TRACE_ID, "trace-bk-82")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(bookingPayload))
                        .andReturn();
                return res.getResponse().getContentAsString();
            });
        }
        List<Future<String>> futures = new ArrayList<>();
        for (Callable<String> task : tasks) {
            futures.add(pool.submit(task));
        }
        gate.countDown();

        Set<UUID> createdBookingIds = new HashSet<>();
        UUID bookingId = null;
        UUID orderId = null;
        for (Future<String> future : futures) {
            JsonNode root = objectMapper.readTree(future.get(15, TimeUnit.SECONDS));
            if (!root.get("isError").asBoolean(true)) {
                UUID bId = UUID.fromString(root.at("/data/bookingId").asString());
                UUID oId = UUID.fromString(root.at("/data/orderId").asString());
                createdBookingIds.add(bId);
                bookingId = bId;
                orderId = oId;
            }
        }
        pool.shutdownNow();

        assertThat(createdBookingIds).hasSize(1);
        assertThat(customerLookupInTx.get()).isFalse();

        // Confirm booking
        mockMvc.perform(post("/api/v1/bookings/" + bookingId + "/confirm")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .header(SecurityConstants.HEADER_TRACE_ID, "trace-conf-82"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CONFIRMED"));

        // Assign provider A and inspect emitted OrderAssigned + OrderStatusChanged outbox payloads
        MvcResult assignRes = mockMvc.perform(post("/api/v1/orders/" + orderId + "/assign")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .header(SecurityConstants.HEADER_TRACE_ID, "trace-assign-82")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"providerId\":\"%s\",\"notes\":\"Initial assign\"}".formatted(providerIdA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.providerId").value(providerIdA.toString()))
                .andReturn();
        UUID assignmentIdA = UUID.fromString(objectMapper.readTree(assignRes.getResponse().getContentAsString())
                .at("/data/assignmentId").asString());

        UUID finalOrderId = orderId;
        List<OutboxEventEntity> orderEvents = outboxEventRepository.findAll().stream()
                .filter(e -> finalOrderId.equals(e.getAggregateId()))
                .toList();

        OutboxEventEntity assignedEvt = orderEvents.stream()
                .filter(e -> MessagingConstants.EVENT_ORDER_ASSIGNED.equals(e.getEventType()))
                .findFirst().orElseThrow();
        JsonNode assignedPayload = objectMapper.readTree(assignedEvt.getPayload());
        assertThat(assignedEvt.getCorrelationId()).isEqualTo("trace-assign-82");
        assertThat(assignedPayload.get("customerId").asString()).isEqualTo(customerId.toString());

        OutboxEventEntity assignStatusEvt = orderEvents.stream()
                .filter(e -> MessagingConstants.EVENT_ORDER_STATUS_CHANGED.equals(e.getEventType())
                        && "ASSIGNED".equals(readJsonText(e.getPayload(), "newStatus")))
                .findFirst().orElseThrow();
        JsonNode assignStatusPayload = objectMapper.readTree(assignStatusEvt.getPayload());
        assertThat(assignStatusPayload.get("customerId").asString()).isEqualTo(customerId.toString());
        assertThat(assignStatusPayload.get("reason").asString()).contains(providerIdA.toString());

        // Provider A rejects assignment -> returns order to CONFIRMED & emits OrderStatusChanged with customerId
        mockMvc.perform(post("/api/v1/orders/" + orderId + "/assignments/" + assignmentIdA + "/respond")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + providerTokenA)
                        .header(SecurityConstants.HEADER_TRACE_ID, "trace-reject-82")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accepted\":false,\"notes\":\"Schedule conflict\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REJECTED"));

        mockMvc.perform(get("/api/v1/orders/" + orderId)
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CONFIRMED"));

        assertThat(outboxEventRepository.findAll().stream()
                .filter(e -> finalOrderId.equals(e.getAggregateId())
                        && MessagingConstants.EVENT_ORDER_STATUS_CHANGED.equals(e.getEventType())))
                .anySatisfy(e -> {
                    assertThat(readJsonText(e.getPayload(), "previousStatus")).isEqualTo("ASSIGNED");
                    assertThat(readJsonText(e.getPayload(), "newStatus")).isEqualTo("CONFIRMED");
                    assertThat(readJsonText(e.getPayload(), "customerId")).isEqualTo(customerId.toString());
                });

        // Re-assign to provider B then reassign to provider A; remote check MUST run outside DB tx
        mockMvc.perform(post("/api/v1/orders/" + orderId + "/assign")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"providerId\":\"%s\"}".formatted(providerIdB)))
                .andExpect(status().isOk());

        providerLookupInTx.set(true);
        mockMvc.perform(post("/api/v1/orders/" + orderId + "/reassign")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .header(SecurityConstants.HEADER_TRACE_ID, "trace-reassign-82")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetProviderId\":\"%s\",\"reason\":\"Closer specialist\"}".formatted(providerIdA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.providerId").value(providerIdA.toString()));
        assertThat(providerLookupInTx.get()).isFalse();

        // Complete lifecycle & confirm provider capacity is released
        mockMvc.perform(post("/api/v1/orders/" + orderId + "/start")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("IN_PROGRESS"));
        mockMvc.perform(post("/api/v1/orders/" + orderId + "/complete")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"));

        assertThat(providerRepository.findByProviderId(providerIdA).orElseThrow().getActiveAssignmentCount()).isZero();

        // EmployeeUpdated event synchronization: SUSPENDED -> false, DOCUMENT_UPLOADED preserves, ACTIVE -> true
        Instant futureTs = Instant.now().plusSeconds(120);
        lifecycleEventHandler.processEvent(
                "emp-upd-susp-" + UUID.randomUUID(),
                MessagingConstants.EVENT_EMPLOYEE_UPDATED,
                1,
                "trace-emp-upd-1",
                futureTs,
                """
                        {"employeeId":"%s","employmentStatus":"ACTIVE","accountStatus":"SUSPENDED","occurredAt":"%s"}
                        """.formatted(providerIdA, futureTs)
        );
        assertThat(providerRepository.findByProviderId(providerIdA).orElseThrow().isAccountActive()).isFalse();
        assertThat(providerRepository.findByProviderId(providerIdA).orElseThrow().isAvailable()).isFalse();

        lifecycleEventHandler.processEvent(
                "emp-upd-doc-" + UUID.randomUUID(),
                MessagingConstants.EVENT_EMPLOYEE_UPDATED,
                1,
                "trace-emp-doc",
                futureTs.plusSeconds(10),
                """
                        {"employeeId":"%s","action":"DOCUMENT_UPLOADED","occurredAt":"%s"}
                        """.formatted(providerIdB, futureTs.plusSeconds(10))
        );
        assertThat(providerRepository.findByProviderId(providerIdB).orElseThrow().isAccountActive()).isTrue();

        lifecycleEventHandler.processEvent(
                "emp-upd-act-" + UUID.randomUUID(),
                MessagingConstants.EVENT_EMPLOYEE_UPDATED,
                1,
                "trace-emp-upd-2",
                futureTs.plusSeconds(20),
                """
                        {"employeeId":"%s","employmentStatus":"ACTIVE","accountStatus":"ACTIVE","occurredAt":"%s"}
                        """.formatted(providerIdA, futureTs.plusSeconds(20))
        );
        assertThat(providerRepository.findByProviderId(providerIdA).orElseThrow().isAccountActive()).isTrue();
    }

    private String readJsonText(String json, String field) {
        try {
            JsonNode node = objectMapper.readTree(json).get(field);
            return node == null || node.isNull() ? null : node.asString();
        } catch (Exception ex) {
            return null;
        }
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
                                  "basePrice":400.00,
                                  "unitPrice":0.00,
                                  "minPrice":100.00,
                                  "maxPrice":5000.00
                                }
                                """.formatted(catId, code, name, PricingModel.FIXED)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/serviceId").asString());
    }

    private void registerProvider(String adminToken, UUID providerId, String code, String name, UUID svcId) throws Exception {
        String body = objectMapper.writeValueAsString(new LinkedHashMap<String, Object>() {{
            put("sourceType", ProviderSourceType.EMPLOYEE);
            put("providerCode", code);
            put("displayName", name);
            put("available", true);
            put("latitude", 28.6139);
            put("longitude", 77.2090);
            put("serviceRadiusKm", 25.0);
            put("maxConcurrentOrders", 2);
            put("capableServiceIds", Set.of(svcId));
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
