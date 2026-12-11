package com.auth.main.infrastructure.config;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthOpenApiDocumentationTest {

    @Nested
    @SpringBootTest
    @ActiveProfiles("test")
    class EnabledOpenApiSpecTest {

        @Autowired
        private WebApplicationContext context;

        @Autowired
        private ObjectMapper objectMapper;

        private MockMvc mockMvc;

        @BeforeEach
        void setup() {
            mockMvc = MockMvcBuilders.webAppContextSetup(context)
                    .apply(SecurityMockMvcConfigurers.springSecurity())
                    .build();
        }

        @Test
        void openApiSpecDocumentsAll31EndpointsWithAccurateSecurityAndSchemas() throws Exception {
            MvcResult result = mockMvc.perform(get("/v3/api-docs"))
                    .andExpect(status().isOk())
                    .andReturn();

            JsonNode spec = objectMapper.readTree(result.getResponse().getContentAsString());
            assertEquals("3.0.3", spec.path("openapi").asString());
            assertEquals("/", spec.path("servers").get(0).path("url").asString());
            assertEquals("bearer", spec.path("components").path("securitySchemes").path("bearerAuth").path("scheme").asString());
            assertTrue(spec.path("components").path("schemas").has("ApiErrorResponse"));
            assertTrue(spec.path("components").path("schemas").has("RegisterRequest"));
            assertTrue(spec.path("components").path("schemas").has("LoginRequest"));
            assertTrue(spec.path("components").path("schemas").has("AuthTokenResponse"));

            JsonNode paths = spec.path("paths");
            int operationCount = 0;
            Set<String> operationIds = new HashSet<>();
            Set<String> observedRoutes = new HashSet<>();

            for (Map.Entry<String, JsonNode> pathEntry : paths.properties()) {
                String path = pathEntry.getKey();
                assertFalse(path.contains("/actuator"), "Actuator path leaked: " + path);
                assertFalse(path.contains("/internal"), "Internal path leaked: " + path);

                for (Map.Entry<String, JsonNode> methodEntry : pathEntry.getValue().properties()) {
                    String method = methodEntry.getKey().toUpperCase();
                    if (!Set.of("GET", "POST", "PUT", "PATCH", "DELETE").contains(method)) {
                        continue;
                    }
                    operationCount++;
                    observedRoutes.add(method + " " + path);
                    JsonNode op = methodEntry.getValue();

                    String operationId = op.path("operationId").asString();
                    assertFalse(operationId.isBlank());
                    assertTrue(operationIds.add(operationId), "Duplicate operationId: " + operationId);

                    for (JsonNode param : op.path("parameters")) {
                        String paramName = param.path("name").asString();
                        assertFalse(Set.of("httpRequest", "actor", "currentUser", "authentication").contains(paramName),
                                "Leaked internal parameter " + paramName + " on " + method + " " + path);
                    }
                }
            }

            assertEquals(31, operationCount, "Expected exactly 31 Auth Service REST operations, found: " + observedRoutes);

            Set<String> publicRoutes = Set.of(
                    "POST /api/v1/auth/register",
                    "POST /api/v1/auth/login",
                    "POST /api/v1/auth/refresh",
                    "POST /api/v1/auth/verify-email",
                    "POST /api/v1/auth/resend-verification",
                    "POST /api/v1/auth/password/forgot",
                    "POST /api/v1/auth/password/reset"
            );
            for (String route : publicRoutes) {
                assertTrue(observedRoutes.contains(route), "Missing route: " + route);
            }

            for (String route : observedRoutes) {
                String[] parts = route.split(" ", 2);
                JsonNode op = paths.path(parts[1]).path(parts[0].toLowerCase());
                JsonNode security = op.path("security");
                if (publicRoutes.contains(route)) {
                    assertTrue(security.isArray() && security.isEmpty(), "Public route must have empty security: " + route);
                } else {
                    assertTrue(security.isArray() && !security.isEmpty(), "Protected route must require bearerAuth: " + route);
                    assertTrue(security.get(0).has("bearerAuth"), "Missing bearerAuth requirement on " + route);
                }
            }

            // 201 creation responses
            assertTrue(paths.path("/api/v1/auth/register").path("post").path("responses").has("201"));
            assertTrue(paths.path("/api/v1/rbac/permissions").path("post").path("responses").has("201"));
            assertTrue(paths.path("/api/v1/rbac/roles").path("post").path("responses").has("201"));

            // 204 DELETE responses without response body
            for (String deletePath : Set.of(
                    "/api/v1/rbac/permissions/{permissionId}",
                    "/api/v1/rbac/roles/{roleId}",
                    "/api/v1/rbac/users/{userId}/roles/{roleId}"
            )) {
                JsonNode deleteResponses = paths.path(deletePath).path("delete").path("responses");
                assertFalse(deleteResponses.has("200"), "DELETE 204 endpoint should not list 200: " + deletePath);
                assertTrue(deleteResponses.has("204"), "DELETE endpoint missing 204: " + deletePath);
                assertFalse(deleteResponses.path("204").has("content"), "HTTP 204 must have no response body: " + deletePath);
            }

            // Pageable query parameters documented on list endpoints
            Set<String> queryNames = new HashSet<>();
            for (JsonNode param : paths.path("/api/v1/rbac/roles").path("get").path("parameters")) {
                queryNames.add(param.path("name").asString());
            }
            assertTrue(queryNames.contains("page") || queryNames.contains("size"),
                    "Expected pagination query parameters on listRoles, found: " + queryNames);
        }
    }

    @Nested
    @SpringBootTest(properties = "springdoc.api-docs.enabled=false")
    @ActiveProfiles("test")
    class DisabledOpenApiSpecTest {

        @Autowired
        private WebApplicationContext context;

        @Test
        void apiDocsEndpointIsNotAccessibleWhenDisabled() throws Exception {
            MockMvc mockMvc = MockMvcBuilders.webAppContextSetup(context)
                    .apply(SecurityMockMvcConfigurers.springSecurity())
                    .build();

            int statusCode = mockMvc.perform(get("/v3/api-docs"))
                    .andReturn()
                    .getResponse()
                    .getStatus();
            assertNotEquals(200, statusCode, "OpenAPI endpoint must not return 200 when springdoc.api-docs.enabled=false");
        }
    }
}
