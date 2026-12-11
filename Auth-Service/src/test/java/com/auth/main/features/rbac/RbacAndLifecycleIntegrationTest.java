package com.auth.main.features.rbac;

import com.auth.main.features.authentication.domain.enums.AccountStatus;
import com.auth.main.features.authentication.infrastructure.persistence.entity.AuthUserEntity;
import com.auth.main.features.authentication.infrastructure.persistence.repository.JpaAuthUserRepository;
import com.auth.main.features.rbac.infrastructure.persistence.entity.RoleEntity;
import com.auth.main.features.rbac.infrastructure.persistence.entity.UserRoleEntity;
import com.auth.main.features.rbac.infrastructure.persistence.repository.JpaRoleRepository;
import com.auth.main.features.rbac.infrastructure.persistence.repository.JpaUserRoleRepository;
import com.auth.main.infrastructure.config.AuthProperties;
import com.auth.main.infrastructure.messaging.OutboxEventEntity;
import com.auth.main.infrastructure.messaging.OutboxEventRepository;
import com.auth.main.shared.constants.MessagingConstants;
import com.auth.main.shared.constants.SecurityConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
class RbacAndLifecycleIntegrationTest {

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
    private OutboxEventRepository outboxEventRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private AuthProperties authProperties;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(SecurityMockMvcConfigurers.springSecurity())
                .build();
    }

    @Test
    void rbacRolePermissionCrudCacheInvalidationAndDeletionChecks() throws Exception {
        String superAdminEmail = "super-" + UUID.randomUUID() + "@kaamio.test";
        String targetEmail = "target-" + UUID.randomUUID() + "@kaamio.test";
        String pass = "Str0ng!Admin2026";

        UUID superAdminId = createActiveUserWithRole(superAdminEmail, pass, SecurityConstants.ROLE_SUPER_ADMIN);
        UUID targetUserId = createActiveUserWithRole(targetEmail, pass, SecurityConstants.ROLE_CUSTOMER);

        String superToken = loginAndGetAccessToken(superAdminEmail, pass);

        // 1. Create custom permission
        String permCode = "core:booking:read:" + UUID.randomUUID().toString().substring(0, 6);
        MvcResult permRes = mockMvc.perform(post("/api/v1/rbac/permissions")
                        .header("Authorization", "Bearer " + superToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "code", permCode,
                                "resource", "booking-" + UUID.randomUUID().toString().substring(0, 6),
                                "action", "read",
                                "description", "Read bookings"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.code").value(permCode))
                .andReturn();
        String permissionId = objectMapper.readTree(permRes.getResponse().getContentAsString())
                .get("data").get("id").asString();

        // 2. Create custom role with hierarchy 30 and permission
        String roleName = "ROLE_SUPPORT_" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        MvcResult roleRes = mockMvc.perform(post("/api/v1/rbac/roles")
                        .header("Authorization", "Bearer " + superToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", roleName,
                                "description", "Support agent role",
                                "hierarchyLevel", 30,
                                "permissionCodes", Set.of("auth:account:read")
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.name").value(roleName))
                .andReturn();
        String roleId = objectMapper.readTree(roleRes.getResponse().getContentAsString())
                .get("data").get("id").asString();

        // 3. Assign role to target user
        mockMvc.perform(post("/api/v1/rbac/users/{userId}/roles/{roleId}", targetUserId, roleId)
                        .header("Authorization", "Bearer " + superToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.effectivePermissions").isArray());

        // 4. Evaluate permission (populates cache)
        mockMvc.perform(post("/api/v1/rbac/permissions/evaluate")
                        .header(SecurityConstants.HEADER_INTERNAL_SECRET, authProperties.getSecurity().getInternalServiceSecret())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "userId", targetUserId,
                                "requiredPermissions", Set.of(permCode),
                                "requireAll", true
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.allowed").value(false));

        // 5. Update role permissions -> immediately invalidates cached snapshot & records outbox event
        mockMvc.perform(put("/api/v1/rbac/roles/{roleId}/permissions", roleId)
                        .header("Authorization", "Bearer " + superToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "permissionCodes", Set.of("auth:account:read", permCode)
                        ))))
                .andExpect(status().isOk());

        // Re-evaluate immediately: newly granted permission MUST be visible (cache invalidated!)
        mockMvc.perform(post("/api/v1/rbac/permissions/evaluate")
                        .header(SecurityConstants.HEADER_INTERNAL_SECRET, authProperties.getSecurity().getInternalServiceSecret())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "userId", targetUserId,
                                "requiredPermissions", Set.of(permCode),
                                "requireAll", true
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.allowed").value(true));

        List<OutboxEventEntity> outbox = outboxEventRepository.findAll();
        assertTrue(outbox.stream().anyMatch(e -> MessagingConstants.EVENT_PERMISSIONS_INVALIDATED.equals(e.getEventType())));

        // 6. Deleting assigned role must fail with 409 AUTH_ROLE_IN_USE
        mockMvc.perform(delete("/api/v1/rbac/roles/{roleId}", roleId)
                        .header("Authorization", "Bearer " + superToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.metadata.errorCode").value("AUTH_ROLE_IN_USE"));

        // 7. Revoke role -> delete role -> delete permission (204 with empty body)
        mockMvc.perform(delete("/api/v1/rbac/users/{userId}/roles/{roleId}", targetUserId, roleId)
                        .header("Authorization", "Bearer " + superToken))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));

        mockMvc.perform(delete("/api/v1/rbac/roles/{roleId}", roleId)
                        .header("Authorization", "Bearer " + superToken))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));

        mockMvc.perform(delete("/api/v1/rbac/permissions/{permissionId}", permissionId)
                        .header("Authorization", "Bearer " + superToken))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
    }

    @Test
    void privilegeEscalationAndAccountLifecycleStateTransitionsAreEnforced() throws Exception {
        String adminEmail = "admin-" + UUID.randomUUID() + "@kaamio.test";
        String superEmail = "super2-" + UUID.randomUUID() + "@kaamio.test";
        String customerEmail = "cust-" + UUID.randomUUID() + "@kaamio.test";
        String pass = "Str0ng!Ops2026";

        createActiveUserWithRole(adminEmail, pass, SecurityConstants.ROLE_ADMIN);
        UUID superId = createActiveUserWithRole(superEmail, pass, SecurityConstants.ROLE_SUPER_ADMIN);
        UUID customerId = createActiveUserWithRole(customerEmail, pass, SecurityConstants.ROLE_CUSTOMER);

        String adminToken = loginAndGetAccessToken(adminEmail, pass);
        String customerToken = loginAndGetAccessToken(customerEmail, pass);

        // Customer cannot read roles
        mockMvc.perform(get("/api/v1/rbac/roles")
                        .header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.metadata.errorCode").value("AUTH_FORBIDDEN"));

        // Admin cannot create a role with hierarchy >= 80
        mockMvc.perform(post("/api/v1/rbac/roles")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "ROLE_ESCALATE_" + UUID.randomUUID().toString().substring(0, 5),
                                "hierarchyLevel", 90
                        ))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.metadata.errorCode").value("AUTH_PRIVILEGE_ESCALATION_DENIED"));

        // Admin cannot suspend Super Admin
        mockMvc.perform(post("/api/v1/accounts/{userId}/suspend", superId)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"unauthorized\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.metadata.errorCode").value("AUTH_PRIVILEGE_ESCALATION_DENIED"));

        // Admin suspends customer -> customer's active access token is immediately rejected
        mockMvc.perform(post("/api/v1/accounts/{userId}/suspend", customerId)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"policy violation\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SUSPENDED"));

        mockMvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.metadata.errorCode").value("AUTH_TOKEN_REVOKED"));

        // Suspending an already suspended account returns 409 CONFLICT
        mockMvc.perform(post("/api/v1/accounts/{userId}/suspend", customerId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.metadata.errorCode").value("AUTH_INVALID_ACCOUNT_STATE"));

        // Admin activates customer -> customer can log in again
        mockMvc.perform(post("/api/v1/accounts/{userId}/activate", customerId)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"appeal approved\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));

        String newCustomerToken = loginAndGetAccessToken(customerEmail, pass);
        mockMvc.perform(get("/api/v1/accounts/{userId}", customerId)
                        .header("Authorization", "Bearer " + newCustomerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));

        // Self-deactivation succeeds and invalidates active token
        mockMvc.perform(post("/api/v1/accounts/{userId}/deactivate", customerId)
                        .header("Authorization", "Bearer " + newCustomerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DEACTIVATED"));

        mockMvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer " + newCustomerToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.metadata.errorCode").value("AUTH_TOKEN_REVOKED"));
    }

    @Test
    void activeStatusDoesNotAutomaticallyVerifyEmailAndConcurrentSuspensionAllowsOneWinner() throws Exception {
        String adminEmail = "admin-state-" + UUID.randomUUID() + "@kaamio.test";
        String unverifiedEmail = "unverified-" + UUID.randomUUID() + "@kaamio.test";
        String pass = "Str0ng!State2026";

        createActiveUserWithRole(adminEmail, pass, SecurityConstants.ROLE_ADMIN);
        String adminToken = loginAndGetAccessToken(adminEmail, pass);

        MvcResult regResult = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", unverifiedEmail,
                                "password", pass,
                                "accountType", "CUSTOMER"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();

        String targetUserId = objectMapper.readTree(regResult.getResponse().getContentAsString())
                .get("data").get("userId").asString();

        // Admin activates account -> status becomes ACTIVE, emailVerified remains FALSE
        mockMvc.perform(post("/api/v1/accounts/{userId}/activate", targetUserId)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"manual activation\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.emailVerified").value(false));

        // Login still enforces email verification when requireEmailVerification=true
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", unverifiedEmail,
                                "password", pass
                        ))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.metadata.errorCode").value("AUTH_ACCOUNT_NOT_VERIFIED"));

        // Concurrent suspend requests allow only one transition
        int threads = 4;
        CountDownLatch gate = new CountDownLatch(1);
        AtomicInteger succeeded = new AtomicInteger(0);
        AtomicInteger conflicted = new AtomicInteger(0);

        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            java.util.List<Future<?>> futures = new java.util.ArrayList<>(threads);
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    gate.await();
                    MvcResult res = mockMvc.perform(post("/api/v1/accounts/{userId}/suspend", targetUserId)
                                    .header("Authorization", "Bearer " + adminToken)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("{\"reason\":\"concurrent check\"}"))
                            .andReturn();
                    if (res.getResponse().getStatus() == 200) {
                        succeeded.incrementAndGet();
                    } else if (res.getResponse().getStatus() == 409) {
                        conflicted.incrementAndGet();
                    }
                    return null;
                }));
            }
            gate.countDown();
            for (Future<?> future : futures) {
                future.get();
            }
        }

        assertEquals(1, succeeded.get());
        assertEquals(threads - 1, conflicted.get());
    }

    private UUID createActiveUserWithRole(String email, String rawPassword, String roleName) {
        Instant now = Instant.now();
        AuthUserEntity user = new AuthUserEntity();
        user.setId(UUID.randomUUID());
        user.setEmail(email);
        user.setPasswordHash(passwordEncoder.encode(rawPassword));
        user.setStatus(AccountStatus.ACTIVE);
        user.setEmailVerified(true);
        user.setEmailVerifiedAt(now);
        user.setPasswordChangedAt(now);
        user.setCreatedAt(now);
        user.setUpdatedAt(now);
        userRepository.saveAndFlush(user);

        RoleEntity role = roleRepository.findByNameIgnoreCase(roleName).orElseThrow();
        UserRoleEntity ur = new UserRoleEntity();
        ur.setId(new UserRoleEntity.UserRoleId(user.getId(), role.getId()));
        ur.setAssignedBy(user.getId());
        ur.setAssignedAt(now);
        userRoleRepository.saveAndFlush(ur);

        return user.getId();
    }

    private String loginAndGetAccessToken(String email, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email,
                                "password", password
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode root = objectMapper.readTree(res.getResponse().getContentAsString());
        return root.get("data").get("accessToken").asString();
    }
}
