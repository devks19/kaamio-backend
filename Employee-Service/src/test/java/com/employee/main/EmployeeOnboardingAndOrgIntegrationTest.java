package com.employee.main;

import com.employee.main.features.employee.domain.enums.EmploymentStatus;
import com.employee.main.features.employee.domain.enums.EmploymentType;
import com.employee.main.shared.constants.SecurityConstants;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
class EmployeeOnboardingAndOrgIntegrationTest {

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
    void setUpMockMvc() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(SecurityMockMvcConfigurers.springSecurity())
                .build();
    }

    @Test
    void enforcesAuthenticationAndRbacAndStandardResponseEnvelope() throws Exception {
        mockMvc.perform(get("/api/v1/employees"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.isError").value(true))
                .andExpect(jsonPath("$.metadata.errorCode").value("EMPLOYEE_UNAUTHORIZED"));

        String employeeToken = createToken(UUID.randomUUID(), List.of("ROLE_USER"));

        mockMvc.perform(post("/api/v1/departments")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + employeeToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"OPS\",\"name\":\"Operations\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.isError").value(true))
                .andExpect(jsonPath("$.metadata.errorCode").value("EMPLOYEE_FORBIDDEN"));

        mockMvc.perform(post("/api/v1/employees")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + employeeToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "authUserId":"%s",
                                  "workEmail":"unauth@kaamio.test",
                                  "fullName":"Unauthorized User",
                                  "employmentType":"FULL_TIME",
                                  "joiningDate":"2026-12-01"
                                }
                                """.formatted(UUID.randomUUID())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.isError").value(true))
                .andExpect(jsonPath("$.metadata.errorCode").value("EMPLOYEE_FORBIDDEN"));

        String adminToken = createToken(UUID.randomUUID(), List.of("ROLE_ADMIN"));
        mockMvc.perform(post("/api/v1/employees")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.isError").value(true))
                .andExpect(jsonPath("$.metadata.errorCode").value("EMPLOYEE_VALIDATION_ERROR"))
                .andExpect(jsonPath("$.metadata.validationErrors.workEmail").isNotEmpty());
    }

    @Test
    void managesDepartmentsDesignationsWithInUseConflictAndCacheInvalidation() throws Exception {
        String adminToken = createToken(UUID.randomUUID(), List.of("ROLE_ADMIN"));
        String uniqueSuffix = UUID.randomUUID().toString().substring(0, 8);

        MvcResult deptCreate = mockMvc.perform(post("/api/v1/departments")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"ENG_%s","name":"Engineering %s","description":"Core R&D"}
                                """.formatted(uniqueSuffix, uniqueSuffix)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.isError").value(false))
                .andReturn();
        UUID deptId = UUID.fromString(objectMapper.readTree(deptCreate.getResponse().getContentAsString())
                .at("/data/departmentId").asString());

        // Populate catalog cache then update department to verify immediate eviction
        mockMvc.perform(get("/api/v1/departments")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());

        mockMvc.perform(put("/api/v1/departments/" + deptId)
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"ENG_%s","name":"Platform Engineering %s","description":"Updated","active":true}
                                """.formatted(uniqueSuffix, uniqueSuffix)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("Platform Engineering " + uniqueSuffix));

        MvcResult cachedAfterUpdate = mockMvc.perform(get("/api/v1/departments")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(cachedAfterUpdate.getResponse().getContentAsString())
                .contains("Platform Engineering " + uniqueSuffix);

        MvcResult desigCreate = mockMvc.perform(post("/api/v1/designations")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"SWE_%s","title":"Staff Engineer %s","gradeLevel":7}
                                """.formatted(uniqueSuffix, uniqueSuffix)))
                .andExpect(status().isCreated())
                .andReturn();
        UUID desigId = UUID.fromString(objectMapper.readTree(desigCreate.getResponse().getContentAsString())
                .at("/data/designationId").asString());

        UUID empAuthId = UUID.randomUUID();
        createEmployeeViaApi(adminToken, empAuthId, "emp-" + uniqueSuffix + "@kaamio.test",
                "Kiran Shah", deptId, desigId, null, EmploymentType.FULL_TIME, EmploymentStatus.ACTIVE);

        // Attempt delete while assigned -> 409 CONFLICT
        mockMvc.perform(delete("/api/v1/departments/" + deptId)
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.metadata.errorCode").value("DEPARTMENT_IN_USE"));

        mockMvc.perform(delete("/api/v1/designations/" + desigId)
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.metadata.errorCode").value("DESIGNATION_IN_USE"));

        // Unused department/designation can be deleted cleanly (204)
        MvcResult unusedDeptRes = mockMvc.perform(post("/api/v1/departments")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"TMP_%s","name":"Temporary Dept %s"}
                                """.formatted(uniqueSuffix, uniqueSuffix)))
                .andExpect(status().isCreated())
                .andReturn();
        UUID unusedDeptId = UUID.fromString(objectMapper.readTree(unusedDeptRes.getResponse().getContentAsString())
                .at("/data/departmentId").asString());

        mockMvc.perform(delete("/api/v1/departments/" + unusedDeptId)
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isNoContent());
    }

    @Test
    void handlesOnboardingSearchCacheOptimisticLockAndStatusHistory() throws Exception {
        String adminToken = createToken(UUID.randomUUID(), List.of("ROLE_ADMIN"));
        UUID userAuthId = UUID.randomUUID();
        String userToken = createToken(userAuthId, List.of("ROLE_USER"));
        String unique = UUID.randomUUID().toString().substring(0, 8);

        JsonNode created = createEmployeeViaApi(adminToken, userAuthId, "maya-" + unique + "@kaamio.test",
                "Maya Nair", null, null, null, EmploymentType.FULL_TIME, EmploymentStatus.ONBOARDING);
        UUID employeeId = UUID.fromString(created.get("employeeId").asString());
        String code = created.get("employeeCode").asString();
        long initialVersion = created.get("version").asLong();

        assertThat(code).startsWith("EMP-");

        // Duplicate authUserId & email rejected
        mockMvc.perform(post("/api/v1/employees")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "authUserId":"%s",
                                  "workEmail":"other-%s@kaamio.test",
                                  "fullName":"Duplicate User",
                                  "employmentType":"FULL_TIME",
                                  "joiningDate":"2026-12-01"
                                }
                                """.formatted(userAuthId, unique)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.metadata.errorCode").value("EMPLOYEE_ALREADY_EXISTS"));

        // Owner /me and /summary
        mockMvc.perform(get("/api/v1/employees/me")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.employeeId").value(employeeId.toString()));

        mockMvc.perform(get("/api/v1/employees/" + employeeId + "/summary")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fullName").value("Maya Nair"));

        // Update via PATCH updates summary cache too
        mockMvc.perform(patch("/api/v1/employees/" + employeeId)
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fullName":"Maya Nair Updated","workLocation":"Bengaluru","version":%d}
                                """.formatted(initialVersion)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fullName").value("Maya Nair Updated"));

        mockMvc.perform(get("/api/v1/employees/" + employeeId + "/summary")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fullName").value("Maya Nair Updated"));

        // Stale version conflict rejected
        mockMvc.perform(patch("/api/v1/employees/" + employeeId)
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"workLocation":"Mumbai","version":%d}
                                """.formatted(initialVersion)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.metadata.errorCode").value("EMPLOYEE_DATA_CONFLICT"));

        // Search pagination filter
        mockMvc.perform(get("/api/v1/employees")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .param("search", "Maya Nair Updated")
                        .param("status", "ONBOARDING"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].employeeId").value(employeeId.toString()))
                .andExpect(jsonPath("$.metadata.pagination.totalElements").value(1));

        // Status transitions ONBOARDING -> ACTIVE -> TERMINATED, then reject TERMINATED -> ACTIVE
        mockMvc.perform(patch("/api/v1/employees/" + employeeId + "/status")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACTIVE\",\"reason\":\"Completed onboarding\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.employmentStatus").value("ACTIVE"));

        mockMvc.perform(patch("/api/v1/employees/" + employeeId + "/status")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"TERMINATED\",\"reason\":\"Contract ended\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.employmentStatus").value("TERMINATED"));

        mockMvc.perform(patch("/api/v1/employees/" + employeeId + "/status")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACTIVE\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.metadata.errorCode").value("INVALID_EMPLOYMENT_STATE"));

        mockMvc.perform(get("/api/v1/employees/" + employeeId + "/history")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.metadata.pagination.totalElements").value(4));
    }

    @Test
    void buildsHierarchyViaRecursiveCteAndPreventsCyclesUnderConcurrency() throws Exception {
        String adminToken = createToken(UUID.randomUUID(), List.of("ROLE_ADMIN"));
        String sfx = UUID.randomUUID().toString().substring(0, 6);

        UUID ceoId = UUID.fromString(createEmployeeViaApi(adminToken, UUID.randomUUID(), "ceo-" + sfx + "@kaamio.test",
                "CEO Lead", null, null, null, EmploymentType.FULL_TIME, EmploymentStatus.ACTIVE).get("employeeId").asString());
        UUID vpId = UUID.fromString(createEmployeeViaApi(adminToken, UUID.randomUUID(), "vp-" + sfx + "@kaamio.test",
                "VP Tech", null, null, ceoId, EmploymentType.FULL_TIME, EmploymentStatus.ACTIVE).get("employeeId").asString());
        UUID engId = UUID.fromString(createEmployeeViaApi(adminToken, UUID.randomUUID(), "eng-" + sfx + "@kaamio.test",
                "Senior Eng", null, null, vpId, EmploymentType.FULL_TIME, EmploymentStatus.ACTIVE).get("employeeId").asString());

        // Self reporting fails
        mockMvc.perform(put("/api/v1/employees/" + ceoId + "/manager")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"managerId\":\"" + ceoId + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.metadata.errorCode").value("INVALID_MANAGER_ASSIGNMENT"));

        // Indirect cycle CEO -> Eng fails
        mockMvc.perform(put("/api/v1/employees/" + ceoId + "/manager")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"managerId\":\"" + engId + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.metadata.errorCode").value("CIRCULAR_REPORTING_DETECTED"));

        // Verify CTE hierarchy on VP & CEO
        mockMvc.perform(get("/api/v1/employees/" + ceoId + "/hierarchy")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.directReports[0].employeeId").value(vpId.toString()))
                .andExpect(jsonPath("$.data.subtreeReports.length()").value(2));

        mockMvc.perform(get("/api/v1/employees/" + engId + "/hierarchy")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.managementChain.length()").value(2))
                .andExpect(jsonPath("$.data.managementChain[0].employeeId").value(vpId.toString()))
                .andExpect(jsonPath("$.data.managementChain[1].employeeId").value(ceoId.toString()));

        // Concurrent mutual manager assignment: X->Y vs Y->X must never deadlock and never allow mutual cycle
        UUID xId = UUID.fromString(createEmployeeViaApi(adminToken, UUID.randomUUID(), "x-" + sfx + "@kaamio.test",
                "Peer X", null, null, null, EmploymentType.FULL_TIME, EmploymentStatus.ACTIVE).get("employeeId").asString());
        UUID yId = UUID.fromString(createEmployeeViaApi(adminToken, UUID.randomUUID(), "y-" + sfx + "@kaamio.test",
                "Peer Y", null, null, null, EmploymentType.FULL_TIME, EmploymentStatus.ACTIVE).get("employeeId").asString());

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Callable<Integer> taskXY = () -> {
                ready.countDown();
                go.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(put("/api/v1/employees/" + xId + "/manager")
                                .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"managerId\":\"" + yId + "\"}"))
                        .andReturn().getResponse().getStatus();
            };
            Callable<Integer> taskYX = () -> {
                ready.countDown();
                go.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(put("/api/v1/employees/" + yId + "/manager")
                                .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"managerId\":\"" + xId + "\"}"))
                        .andReturn().getResponse().getStatus();
            };

            Future<Integer> f1 = pool.submit(taskXY);
            Future<Integer> f2 = pool.submit(taskYX);
            ready.await(5, TimeUnit.SECONDS);
            go.countDown();

            int s1 = f1.get(10, TimeUnit.SECONDS);
            int s2 = f2.get(10, TimeUnit.SECONDS);
            assertThat(List.of(s1, s2)).containsExactlyInAnyOrder(200, 409);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void generatesUniqueSequenceCodesUnderConcurrentOnboarding() throws Exception {
        String adminToken = createToken(UUID.randomUUID(), List.of("ROLE_ADMIN"));
        int threads = 6;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<String>> futures = new ArrayList<>();

        try {
            for (int i = 0; i < threads; i++) {
                final int idx = i;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await(5, TimeUnit.SECONDS);
                    String unique = UUID.randomUUID().toString().substring(0, 8);
                    JsonNode emp = createEmployeeViaApi(
                            adminToken,
                            UUID.randomUUID(),
                            "concurrent-" + idx + "-" + unique + "@kaamio.test",
                            "Concurrent User " + idx,
                            null, null, null,
                            EmploymentType.FULL_TIME,
                            EmploymentStatus.ACTIVE
                    );
                    return emp.get("employeeCode").asString();
                }));
            }
            ready.await(5, TimeUnit.SECONDS);
            go.countDown();

            Set<String> codes = new HashSet<>();
            for (Future<String> future : futures) {
                codes.add(future.get(10, TimeUnit.SECONDS));
            }
            assertThat(codes).hasSize(threads);
        } finally {
            pool.shutdownNow();
        }
    }

    private JsonNode createEmployeeViaApi(
            String token,
            UUID authUserId,
            String email,
            String fullName,
            UUID deptId,
            UUID desigId,
            UUID managerId,
            EmploymentType type,
            EmploymentStatus status
    ) throws Exception {
        String body = objectMapper.writeValueAsString(new java.util.LinkedHashMap<>() {{
            put("authUserId", authUserId);
            put("workEmail", email);
            put("fullName", fullName);
            if (deptId != null) put("departmentId", deptId);
            if (desigId != null) put("designationId", desigId);
            if (managerId != null) put("managerId", managerId);
            put("employmentType", type);
            put("employmentStatus", status);
            put("joiningDate", "2026-12-01");
        }});

        MvcResult result = mockMvc.perform(post("/api/v1/employees")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("data");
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
