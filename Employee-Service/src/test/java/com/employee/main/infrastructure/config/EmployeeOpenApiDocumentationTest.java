package com.employee.main.infrastructure.config;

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
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class EmployeeOpenApiDocumentationTest {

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
        void openApiSpecDocumentsAll29EndpointsWithAccurateSecurityAndSchemas() throws Exception {
            MvcResult result = mockMvc.perform(get("/v3/api-docs"))
                    .andExpect(status().isOk())
                    .andReturn();

            JsonNode spec = objectMapper.readTree(result.getResponse().getContentAsString());
            assertEquals("3.0.3", spec.path("openapi").asString());
            assertEquals("/", spec.path("servers").get(0).path("url").asString());
            assertEquals("bearer", spec.path("components").path("securitySchemes").path("bearerAuth").path("scheme").asString());
            assertTrue(spec.path("components").path("schemas").has("ApiErrorResponse"));
            assertTrue(spec.path("components").path("schemas").has("CreateEmployeeRequest"));
            assertTrue(spec.path("components").path("schemas").has("EmployeeResponse"));
            assertTrue(spec.path("components").path("schemas").has("UploadUrlRequest"));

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

                    JsonNode security = op.path("security");
                    assertTrue(security.isArray() && !security.isEmpty() && security.get(0).has("bearerAuth"),
                            "Employee route must require bearerAuth: " + method + " " + path);

                    for (JsonNode param : op.path("parameters")) {
                        String paramName = param.path("name").asString();
                        assertFalse(Set.of("request", "principal", "authentication").contains(paramName),
                                "Leaked internal parameter " + paramName + " on " + method + " " + path);
                    }
                }
            }

            assertEquals(29, operationCount, "Expected exactly 29 Employee Service REST operations, found: " + observedRoutes);
            assertTrue(paths.path("/api/v1/employees").path("post").path("responses").has("201"));
            assertTrue(paths.path("/api/v1/departments").path("post").path("responses").has("201"));
            assertTrue(paths.path("/api/v1/designations").path("post").path("responses").has("201"));
            assertTrue(paths.path("/api/v1/employees/{employeeId}/documents/upload-url").path("post").path("responses").has("201"));
            assertTrue(paths.path("/api/v1/employees/{employeeId}/documents").path("post").path("responses").has("201"));

            for (String deletePath : Set.of(
                    "/api/v1/employees/{employeeId}/documents/{documentId}",
                    "/api/v1/departments/{departmentId}",
                    "/api/v1/designations/{designationId}"
            )) {
                JsonNode deleteResponses = paths.path(deletePath).path("delete").path("responses");
                assertFalse(deleteResponses.has("200"), "DELETE 204 endpoint should not list 200: " + deletePath);
                assertTrue(deleteResponses.has("204"), "DELETE endpoint missing 204: " + deletePath);
                assertFalse(deleteResponses.path("204").has("content"), "HTTP 204 must have no body: " + deletePath);
            }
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
            assertNotEquals(200, statusCode, "OpenAPI endpoint must not return 200 when disabled");
        }
    }
}
