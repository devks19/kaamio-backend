package com.notification.main;

import com.notification.main.features.delivery.application.port.out.NotificationProviderPort;
import com.notification.main.features.lifecycle.application.service.UpstreamEventDispatcherService;
import com.notification.main.features.lifecycle.infrastructure.persistence.repository.JpaNotificationEventInboxRepository;
import com.notification.main.features.notification.application.service.NotificationApplicationService;
import com.notification.main.features.notification.application.service.NotificationDeliveryService;
import com.notification.main.features.notification.domain.enums.DeliveryStatus;
import com.notification.main.features.notification.domain.enums.FailureClassification;
import com.notification.main.features.notification.domain.enums.NotificationCategory;
import com.notification.main.features.notification.domain.enums.NotificationChannel;
import com.notification.main.features.notification.domain.enums.RecipientType;
import com.notification.main.features.notification.infrastructure.persistence.entity.NotificationEntity;
import com.notification.main.features.notification.infrastructure.persistence.repository.JpaNotificationRepository;
import com.notification.main.infrastructure.client.UpstreamDirectoryAdapter;
import com.notification.main.infrastructure.client.UpstreamDirectoryPort;
import com.notification.main.shared.constants.MessagingConstants;
import com.notification.main.shared.constants.SecurityConstants;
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
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
class NotificationFailureAndEventsIntegrationTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JpaNotificationRepository notificationRepository;

    @Autowired
    private JpaNotificationEventInboxRepository inboxRepository;

    @Autowired
    private UpstreamEventDispatcherService eventDispatcher;

    @Autowired
    private NotificationDeliveryService deliveryService;

    @Autowired
    private NotificationApplicationService notificationAppService;

    @MockitoBean(name = "httpEmailProviderAdapter")
    private NotificationProviderPort mockEmailProvider;

    @MockitoBean(name = "httpSmsProviderAdapter")
    private NotificationProviderPort mockSmsProvider;

    @MockitoBean
    private UpstreamDirectoryAdapter mockDirectory;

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
        when(mockEmailProvider.supports(NotificationChannel.EMAIL)).thenReturn(true);
        when(mockEmailProvider.supports(NotificationChannel.SMS)).thenReturn(false);
        when(mockEmailProvider.providerName()).thenReturn("EMAIL_GW");

        when(mockSmsProvider.supports(NotificationChannel.SMS)).thenReturn(true);
        when(mockSmsProvider.supports(NotificationChannel.EMAIL)).thenReturn(false);
        when(mockSmsProvider.providerName()).thenReturn("SMS_GW");
    }

    @Test
    void handlesConcurrentWorkersRetriesTimeoutsAuthFailureExpiryCrashRecoveryAndManualRetry() throws Exception {
        String adminToken = createToken(UUID.randomUUID(), List.of("ROLE_ADMIN"));

        // 1. Concurrent workers claiming same notification: strictly 1 claims & dispatches to provider
        when(mockEmailProvider.send(any())).thenReturn(
                NotificationProviderPort.ProviderSendResult.acceptedOrSent(
                        DeliveryStatus.SENT, "EMAIL_GW", "ref-conc-1", 10L
                )
        );
        UUID concId = createPendingEmail(adminToken, "conc@example.com", "Concurrent", "Test", Instant.now().plusSeconds(600));
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Callable<Boolean> w1 = () -> { ready.countDown(); go.await(5, TimeUnit.SECONDS); return deliveryService.claimAndDeliver(concId, "worker-1"); };
            Callable<Boolean> w2 = () -> { ready.countDown(); go.await(5, TimeUnit.SECONDS); return deliveryService.claimAndDeliver(concId, "worker-2"); };
            Future<Boolean> f1 = pool.submit(w1);
            Future<Boolean> f2 = pool.submit(w2);
            ready.await(5, TimeUnit.SECONDS);
            go.countDown();
            assertThat(List.of(f1.get(10, TimeUnit.SECONDS), f2.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(true, false);
        } finally {
            pool.shutdownNow();
        }
        assertThat(notificationRepository.findById(concId).orElseThrow().getStatus()).isEqualTo(DeliveryStatus.SENT);

        // 2. Permanent Auth Failure fails immediately on attempt 1 (no retries wasted)
        when(mockEmailProvider.send(any())).thenReturn(
                NotificationProviderPort.ProviderSendResult.failure(
                        "EMAIL_GW", FailureClassification.PERMANENT_AUTH_ERROR, "PROVIDER_AUTH_FAILED", "Bearer secret-key failed 401", 8L
                )
        );
        UUID authFailId = createPendingEmail(adminToken, "authfail@example.com", "AuthFail", "Body", Instant.now().plusSeconds(600));
        deliveryService.claimAndDeliver(authFailId, "w-auth");
        NotificationEntity authFailed = notificationRepository.findById(authFailId).orElseThrow();
        assertThat(authFailed.getStatus()).isEqualTo(DeliveryStatus.FAILED);
        assertThat(authFailed.getAttemptCount()).isEqualTo(1);
        assertThat(authFailed.getFailureReason()).contains("[REDACTED]");

        // 3. Repeated transient failure -> retry -> FAILED -> visible on /failed -> manual /retry recovers & delivers
        when(mockEmailProvider.send(any())).thenReturn(
                NotificationProviderPort.ProviderSendResult.failure(
                        "EMAIL_GW", FailureClassification.RATE_LIMITED, "PROVIDER_429", "Rate limited", 5L
                )
        );
        UUID retryId = createPendingEmail(adminToken, "retry@example.com", "RetrySubj", "Body", Instant.now().plusSeconds(600));
        NotificationEntity rEntity = notificationRepository.findById(retryId).orElseThrow();
        rEntity.setMaxAttempts(2);
        notificationRepository.saveAndFlush(rEntity);

        deliveryService.claimAndDeliver(retryId, "w-r1");
        assertThat(notificationRepository.findById(retryId).orElseThrow().getStatus()).isEqualTo(DeliveryStatus.RETRY_SCHEDULED);

        // Second rate-limit failure exhausts maxAttempts=2 -> FAILED
        NotificationEntity dueNow = notificationRepository.findById(retryId).orElseThrow();
        dueNow.setNextRetryAt(Instant.now().minusSeconds(1));
        notificationRepository.saveAndFlush(dueNow);
        deliveryService.claimAndDeliver(retryId, "w-r2");
        assertThat(notificationRepository.findById(retryId).orElseThrow().getStatus()).isEqualTo(DeliveryStatus.FAILED);

        mockMvc.perform(get("/api/v1/notifications/failed")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].notificationId").value(org.hamcrest.Matchers.hasItem(retryId.toString())));

        // Operator triggers manual retry and provider recovers
        when(mockEmailProvider.send(any())).thenReturn(
                NotificationProviderPort.ProviderSendResult.acceptedOrSent(DeliveryStatus.SENT, "EMAIL_GW", "ref-rec", 4L)
        );
        mockMvc.perform(post("/api/v1/notifications/" + retryId + "/retry")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("RETRY_SCHEDULED"));

        deliveryService.claimAndDeliver(retryId, "w-r3");
        assertThat(notificationRepository.findById(retryId).orElseThrow().getStatus()).isEqualTo(DeliveryStatus.SENT);

        // 4. Exhausted TIMEOUT ends in UNKNOWN (never false DELIVERED)
        when(mockEmailProvider.send(any())).thenReturn(
                NotificationProviderPort.ProviderSendResult.failure("EMAIL_GW", FailureClassification.TIMEOUT, "TIMEOUT", "Read timed out", 5000L)
        );
        UUID timeoutId = createPendingEmail(adminToken, "timeout@example.com", "Timeout", "Body", Instant.now().plusSeconds(600));
        NotificationEntity tEnt = notificationRepository.findById(timeoutId).orElseThrow();
        tEnt.setMaxAttempts(1);
        notificationRepository.saveAndFlush(tEnt);
        deliveryService.claimAndDeliver(timeoutId, "w-to");
        assertThat(notificationRepository.findById(timeoutId).orElseThrow().getStatus()).isEqualTo(DeliveryStatus.UNKNOWN);

        // 5. Notification expires before delivery -> transitions to EXPIRED without invoking provider
        UUID expId = createPendingEmail(adminToken, "expired@example.com", "Expired", "Body", Instant.now().plusSeconds(300));
        NotificationEntity expEnt = notificationRepository.findById(expId).orElseThrow();
        expEnt.setExpiresAt(Instant.now().minusSeconds(10));
        notificationRepository.saveAndFlush(expEnt);
        deliveryService.claimAndDeliver(expId, "w-exp");
        assertThat(notificationRepository.findById(expId).orElseThrow().getStatus()).isEqualTo(DeliveryStatus.EXPIRED);

        // 6. Crash recovery restores stale PROCESSING notification to RETRY_SCHEDULED
        UUID stuckId = createPendingEmail(adminToken, "stuck@example.com", "Stuck", "Body", Instant.now().plusSeconds(600));
        NotificationEntity stuckEnt = notificationRepository.findById(stuckId).orElseThrow();
        stuckEnt.setStatus(DeliveryStatus.PROCESSING);
        stuckEnt.setClaimedBy("dead-pod");
        stuckEnt.setClaimedAt(Instant.now().minusSeconds(600));
        notificationRepository.saveAndFlush(stuckEnt);

        int recovered = deliveryService.recoverStuckProcessingNotifications();
        assertThat(recovered).isGreaterThanOrEqualTo(1);
        assertThat(notificationRepository.findById(stuckId).orElseThrow().getStatus()).isEqualTo(DeliveryStatus.RETRY_SCHEDULED);
    }

    @Test
    void processesUpstreamRabbitEventsIdempotentlyAndRedactsSecurityTokens() {
        UUID userId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        UUID bookingId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();

        when(mockDirectory.resolveCustomerContact(customerId)).thenReturn(
                new UpstreamDirectoryPort.RecipientContact(userId, "Priya Sharma", "priya@example.com", "+919876543210")
        );

        // Duplicate Auth PasswordResetRequested event -> strictly 1 notification & token redacted in inbox + response
        String resetEventId = "auth-reset-" + UUID.randomUUID();
        String resetPayload = """
                {"userId":"%s","email":"priya@example.com","token":"secret-reset-xyz","expiresAt":"2026-12-09T18:00:00Z"}
                """.formatted(userId);

        assertThat(eventDispatcher.processEvent(
                resetEventId, MessagingConstants.EVENT_PASSWORD_RESET_REQUESTED, 1,
                "AUTH_SERVICE", MessagingConstants.ROUTING_AUTH_PASSWORD_RESET, "trace-auth-1", resetPayload
        )).isTrue();
        assertThat(eventDispatcher.processEvent(
                resetEventId, MessagingConstants.EVENT_PASSWORD_RESET_REQUESTED, 1,
                "AUTH_SERVICE", MessagingConstants.ROUTING_AUTH_PASSWORD_RESET, "trace-auth-1", resetPayload
        )).isFalse();

        NotificationEntity securityNotif = notificationRepository.findByEventId(resetEventId).orElseThrow();
        assertThat(securityNotif.getCategory()).isEqualTo(NotificationCategory.SECURITY);
        assertThat(securityNotif.isMandatory()).isTrue();
        assertThat(inboxRepository.findAll())
                .anySatisfy(in -> {
                    if (resetEventId.equals(in.getEventId())) {
                        assertThat(in.getPayload()).doesNotContain("secret-reset-xyz").contains("[REDACTED]");
                    }
                });

        // Core BookingConfirmed triggers BOTH email & SMS notifications idempotently
        String bkEventId = "core-bk-conf-" + UUID.randomUUID();
        String bkPayload = """
                {"bookingId":"%s","orderId":"%s","customerId":"%s","occurredAt":"2026-12-09T12:00:00Z"}
                """.formatted(bookingId, orderId, customerId);
        assertThat(eventDispatcher.processEvent(
                bkEventId, MessagingConstants.EVENT_BOOKING_CONFIRMED, 1,
                "CORE_SERVICE", MessagingConstants.ROUTING_CORE_BOOKING_CONFIRMED, "trace-core-1", bkPayload
        )).isTrue();

        assertThat(notificationRepository.findByEventId(bkEventId)).isPresent();
        assertThat(notificationRepository.findByEventId(bkEventId + ":sms")).isPresent();

        // Direct enqueue without SMS when recipient is Customer via event
        assertThat(notificationRepository.findByEventId(bkEventId + ":sms").orElseThrow().getChannel())
                .isEqualTo(NotificationChannel.SMS);

        // User profile deactivation suppresses non-mandatory notifications safely
        String deactEvtId = "user-deact-" + UUID.randomUUID();
        when(mockDirectory.resolveUserContact(userId)).thenReturn(
                new UpstreamDirectoryPort.RecipientContact(userId, "Priya Sharma", "priya@example.com", "+919876543210")
        );
        assertThat(eventDispatcher.processEvent(
                deactEvtId, MessagingConstants.EVENT_USER_PROFILE_DEACTIVATED, 1,
                "USER_SERVICE", MessagingConstants.ROUTING_USER_PROFILE_DEACTIVATED, "trace-usr-1",
                "{\"userId\":\"%s\",\"reason\":\"SELF_DEACTIVATED\"}".formatted(userId)
        )).isTrue();

        // Verify marketing send is suppressed for deactivated user while mandatory payment receipt still passes
        var suppressed = notificationAppService.submitNotification(
                new com.notification.main.features.notification.api.dto.request.SubmitNotificationRequest(
                        userId, RecipientType.USER, "priya@example.com",
                        NotificationChannel.EMAIL, NotificationCategory.MARKETING, false,
                        null, null, "Promo", "Exclusive offer", null, null
                ),
                "mkt-idem-" + UUID.randomUUID(),
                null
        );
        assertThat(suppressed.status()).isEqualTo(DeliveryStatus.CANCELLED);
        assertThat(suppressed.failureCode()).isEqualTo("SUPPRESSED_BY_PREFERENCE");
        String payEvtId = "core-pay-ok-" + UUID.randomUUID();
        eventDispatcher.processEvent(
                payEvtId, MessagingConstants.EVENT_PAYMENT_SUCCEEDED, 1,
                "CORE_SERVICE", MessagingConstants.ROUTING_CORE_PAYMENT_SUCCEEDED, "trace-pay-1",
                """
                {"paymentId":"%s","paymentReference":"PAY-0001","orderId":"%s","customerId":"%s","amount":499.00,"refundedAmount":0.00,"currency":"INR","status":"SUCCEEDED"}
                """.formatted(UUID.randomUUID(), orderId, customerId)
        );
        assertThat(notificationRepository.findByEventId(payEvtId)).isPresent();
    }

    private UUID createPendingEmail(String token, String dest, String subj, String body, Instant expiresAt) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/notifications")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "recipientUserId":"%s",
                                  "destination":"%s",
                                  "channel":"EMAIL",
                                  "category":"TRANSACTIONAL",
                                  "subject":"%s",
                                  "body":"%s",
                                  "expiresAt":"%s"
                                }
                                """.formatted(UUID.randomUUID(), dest, subj, body, expiresAt)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString())
                .at("/data/notificationId").asString());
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
