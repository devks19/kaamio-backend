package com.employee.main.infrastructure.config;

import com.employee.main.infrastructure.security.AuthenticatedUser;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.BooleanSchema;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import jakarta.validation.Valid;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springdoc.core.utils.SpringDocUtils;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.MethodParameter;
import org.springframework.core.ResolvableType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.method.HandlerMethod;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Configuration
@ConditionalOnProperty(name = "springdoc.api-docs.enabled", havingValue = "true", matchIfMissing = true)
public class OpenApiConfig {

    public static final String SECURITY_SCHEME_BEARER = "bearerAuth";
    private static final String SCHEMA_ERROR_RESPONSE = "ApiErrorResponse";

    private static final Set<String> CREATED_METHODS = Set.of(
            "createEmployee",
            "initiateUpload",
            "confirmUpload",
            "createDepartment",
            "createDesignation"
    );

    static {
        SpringDocUtils.getConfig()
                .addRequestWrapperToIgnore(Authentication.class, AuthenticatedUser.class)
                .addAnnotationsToIgnore(AuthenticationPrincipal.class);
    }

    @Bean
    public OpenAPI employeeServiceOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Kaamio Employee Service API")
                        .version("v1")
                        .description("Employee onboarding, organization departments/designations, reporting hierarchy, and AWS S3 presigned document workflows.")
                        .contact(new Contact().name("Kaamio Platform Engineering")))
                .servers(List.of(new Server().url("/").description("API Gateway Public Entry")))
                .components(new Components()
                        .addSecuritySchemes(SECURITY_SCHEME_BEARER, new SecurityScheme()
                                .name("Authorization")
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")
                                .description("HS256 JWT access token issued by Auth Service."))
                        .addSchemas(SCHEMA_ERROR_RESPONSE, buildErrorEnvelopeSchema()));
    }

    @Bean
    public OpenApiCustomizer openApiVersionCustomizer() {
        return openApi -> openApi.setOpenapi("3.0.3");
    }

    @Bean
    public OperationCustomizer employeeOperationCustomizer() {
        return (operation, handlerMethod) -> {
            operation.addSecurityItem(new SecurityRequirement().addList(SECURITY_SCHEME_BEARER));
            appendAuthorizationDocs(operation, handlerMethod);
            configureResponses(operation, handlerMethod);
            return operation;
        };
    }

    private void appendAuthorizationDocs(Operation operation, HandlerMethod handlerMethod) {
        PreAuthorize preAuthorize = handlerMethod.getMethodAnnotation(PreAuthorize.class);
        if (preAuthorize == null) {
            return;
        }
        String baseDesc = operation.getDescription() != null ? operation.getDescription().trim() : "";
        String suffix = "**Authentication & Authorization:** Bearer JWT required (`" + preAuthorize.value() + "`).";
        operation.setDescription(baseDesc.isEmpty() ? suffix : baseDesc + "\n\n" + suffix);
    }

    private void configureResponses(Operation operation, HandlerMethod handlerMethod) {
        ApiResponses responses = operation.getResponses();
        if (responses == null) {
            responses = new ApiResponses();
            operation.setResponses(responses);
        }

        String methodName = handlerMethod.getMethod().getName();
        if (isVoidResponseEntity(handlerMethod)) {
            responses.remove("200");
            responses.putIfAbsent("204", new ApiResponse().description("Resource deleted successfully with no response body"));
        } else if (CREATED_METHODS.contains(methodName) && responses.containsKey("200")) {
            ApiResponse created = responses.remove("200");
            created.setDescription("Resource created successfully");
            responses.putIfAbsent("201", created);
        }

        boolean hasValidatedInput = hasValidParam(handlerMethod);
        boolean hasPathVar = hasPathVariable(handlerMethod);

        if (hasValidatedInput || hasPathVar || "searchEmployees".equals(methodName)) {
            addErrorResponse(responses, "400",
                    "Validation or malformed request error (check metadata.validationErrors for details)",
                    "/api/v1/employees", "EMPLOYEE_VALIDATION_ERROR");
        }
        addErrorResponse(responses, "401", "Missing, expired, invalid, or revoked Bearer JWT",
                "/api/v1/employees", "EMPLOYEE_UNAUTHORIZED");
        addErrorResponse(responses, "403", "Insufficient permissions or unauthorized employee resource access",
                "/api/v1/employees", "EMPLOYEE_FORBIDDEN");
        if (hasPathVar || Set.of("getCurrentEmployee", "createEmployee").contains(methodName)) {
            addErrorResponse(responses, "404", "Employee, department, designation, or document not found",
                    "/api/v1/employees/{employeeId}", "EMPLOYEE_NOT_FOUND");
        }
        if (Set.of("createEmployee", "updateEmployee", "patchEmployee", "updateEmploymentStatus",
                "assignDepartment", "assignDesignation", "assignManager",
                "initiateUpload", "confirmUpload", "deleteDocument",
                "createDepartment", "updateDepartment", "deleteDepartment",
                "createDesignation", "updateDesignation", "deleteDesignation").contains(methodName)) {
            addErrorResponse(responses, "409",
                    "Duplicate identifier, circular reporting violation, invalid state transition, or optimistic lock conflict",
                    "/api/v1/employees", "EMPLOYEE_DATA_CONFLICT");
        }
        if (Set.of("initiateUpload", "confirmUpload", "generateDownloadUrl", "deleteDocument").contains(methodName)) {
            addErrorResponse(responses, "503", "Document object storage service temporarily unavailable",
                    "/api/v1/employees/{employeeId}/documents", "EMPLOYEE_STORAGE_UNAVAILABLE");
        }
        addErrorResponse(responses, "500", "Unexpected internal server error",
                "/api/v1/employees", "EMPLOYEE_INTERNAL_ERROR");
    }

    private static boolean hasValidParam(HandlerMethod handlerMethod) {
        for (MethodParameter p : handlerMethod.getMethodParameters()) {
            if (p.hasParameterAnnotation(Valid.class)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasPathVariable(HandlerMethod handlerMethod) {
        for (MethodParameter p : handlerMethod.getMethodParameters()) {
            if (p.hasParameterAnnotation(PathVariable.class)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isVoidResponseEntity(HandlerMethod handlerMethod) {
        MethodParameter returnType = handlerMethod.getReturnType();
        if (!ResponseEntity.class.isAssignableFrom(returnType.getParameterType())) {
            return false;
        }
        return Void.class.equals(ResolvableType.forMethodParameter(returnType).resolveGeneric(0));
    }

    private void addErrorResponse(ApiResponses responses, String status, String description, String path, String errorCode) {
        Map<String, Object> metadataExample = new LinkedHashMap<>();
        metadataExample.put("timestamp", "2026-12-09T10:00:00Z");
        metadataExample.put("path", path);
        metadataExample.put("traceId", "trace-id");
        metadataExample.put("errorCode", errorCode);

        Map<String, Object> bodyExample = new LinkedHashMap<>();
        bodyExample.put("isError", true);
        bodyExample.put("message", description);
        bodyExample.put("data", null);
        bodyExample.put("metadata", metadataExample);

        responses.putIfAbsent(status, new ApiResponse()
                .description(description)
                .content(new Content().addMediaType("application/json",
                        new MediaType()
                                .schema(new Schema<>().$ref("#/components/schemas/" + SCHEMA_ERROR_RESPONSE))
                                .example(bodyExample))));
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private Schema<?> buildErrorEnvelopeSchema() {
        Schema metadataSchema = new ObjectSchema()
                .addProperty("timestamp", new StringSchema().format("date-time").example("2026-12-09T10:00:00Z"))
                .addProperty("path", new StringSchema().example("/api/v1/employees"))
                .addProperty("traceId", new StringSchema().example("trace-id"))
                .addProperty("errorCode", new StringSchema().example("EMPLOYEE_NOT_FOUND"))
                .addProperty("validationErrors", new Schema<>().type("object").nullable(true));

        return new ObjectSchema()
                .name(SCHEMA_ERROR_RESPONSE)
                .description("Standard Kaamio error response envelope")
                .addProperty("isError", new BooleanSchema().example(true))
                .addProperty("message", new StringSchema().example("Requested employee was not found"))
                .addProperty("data", new Schema<>().nullable(true).example(null))
                .addProperty("metadata", metadataSchema)
                .required(List.of("isError", "message", "metadata"));
    }
}
