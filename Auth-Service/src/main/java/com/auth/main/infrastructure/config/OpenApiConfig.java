package com.auth.main.infrastructure.config;

import com.auth.main.infrastructure.security.AuthenticatedUser;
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
import org.springframework.web.bind.annotation.PostMapping;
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

    private static final Set<String> PUBLIC_METHODS = Set.of(
            "register",
            "login",
            "refresh",
            "verifyEmail",
            "resendVerification",
            "forgotPassword",
            "resetPassword"
    );

    static {
        SpringDocUtils.getConfig()
                .addRequestWrapperToIgnore(Authentication.class, AuthenticatedUser.class)
                .addAnnotationsToIgnore(AuthenticationPrincipal.class);
    }

    @Bean
    public OpenAPI authServiceOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Kaamio Auth Service API")
                        .version("v1")
                        .description("Authentication, JWT issuance/rotation/revocation, account lifecycle, and RBAC service. "
                                + "Public routes do not require a Bearer token; protected routes require an HS256 JWT issued by Auth Service.")
                        .contact(new Contact().name("Kaamio Platform Engineering")))
                .servers(List.of(new Server().url("/").description("API Gateway Public Entry")))
                .components(new Components()
                        .addSecuritySchemes(SECURITY_SCHEME_BEARER, new SecurityScheme()
                                .name("Authorization")
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")
                                .description("HS256 JWT access token issued by `/api/v1/auth/login` or `/api/v1/auth/refresh`."))
                        .addSchemas(SCHEMA_ERROR_RESPONSE, buildErrorEnvelopeSchema()));
    }

    @Bean
    public OpenApiCustomizer openApiVersionCustomizer() {
        return openApi -> openApi.setOpenapi("3.0.3");
    }

    @Bean
    public OperationCustomizer authOperationCustomizer() {
        return (operation, handlerMethod) -> {
            String methodName = handlerMethod.getMethod().getName();
            boolean isPublic = PUBLIC_METHODS.contains(methodName);

            if (isPublic) {
                operation.setSecurity(List.of());
            } else {
                operation.addSecurityItem(new SecurityRequirement().addList(SECURITY_SCHEME_BEARER));
            }

            appendAuthorizationDocs(operation, handlerMethod, isPublic);
            configureResponses(operation, handlerMethod, isPublic, methodName);
            return operation;
        };
    }

    private void appendAuthorizationDocs(Operation operation, HandlerMethod handlerMethod, boolean isPublic) {
        PreAuthorize preAuthorize = handlerMethod.getMethodAnnotation(PreAuthorize.class);
        String baseDesc = operation.getDescription() != null ? operation.getDescription().trim() : "";
        StringBuilder sb = new StringBuilder(baseDesc);
        if (!baseDesc.isEmpty()) {
            sb.append("\n\n");
        }
        if (isPublic) {
            sb.append("**Authentication:** Public endpoint (no Bearer JWT required).");
        } else if (preAuthorize != null) {
            sb.append("**Authentication & Authorization:** Bearer JWT required (`")
                    .append(preAuthorize.value())
                    .append("`).");
        } else {
            sb.append("**Authentication:** Authenticated user Bearer JWT required.");
        }
        operation.setDescription(sb.toString());
    }

    private void configureResponses(Operation operation, HandlerMethod handlerMethod, boolean isPublic, String methodName) {
        ApiResponses responses = operation.getResponses();
        if (responses == null) {
            responses = new ApiResponses();
            operation.setResponses(responses);
        }

        if (isVoidResponseEntity(handlerMethod)) {
            responses.remove("200");
            responses.putIfAbsent("204", new ApiResponse().description("Operation completed successfully with no response body"));
        } else if (handlerMethod.hasMethodAnnotation(PostMapping.class)
                && ("register".equals(methodName) || "createPermission".equals(methodName) || "createRole".equals(methodName))
                && responses.containsKey("200")) {
            ApiResponse existing200 = responses.remove("200");
            existing200.setDescription("Resource created successfully");
            responses.putIfAbsent("201", existing200);
        }

        boolean hasValidatedInput = hasValidParam(handlerMethod);
        boolean hasPathVar = hasPathVariable(handlerMethod);

        if (hasValidatedInput || hasPathVar) {
            addErrorResponse(responses, "400",
                    "Validation or malformed request error (check metadata.validationErrors for field details)",
                    "/api/v1/auth", "AUTH_VALIDATION_ERROR");
        }
        if (!isPublic || Set.of("login", "refresh", "verifyEmail", "resetPassword").contains(methodName)) {
            addErrorResponse(responses, "401",
                    "Authentication failure (missing/invalid/expired/revoked credentials or token)",
                    "/api/v1/auth", "AUTH_TOKEN_INVALID");
        }
        if (!isPublic || "login".equals(methodName)) {
            addErrorResponse(responses, "403",
                    "Insufficient permissions, unverified email, suspended/deactivated account, or privilege escalation denial",
                    "/api/v1/auth", "AUTH_FORBIDDEN");
        }
        if (hasPathVar || Set.of("verifyEmail", "resetPassword", "getUserRoles", "evaluatePermissions").contains(methodName)) {
            addErrorResponse(responses, "404", "Target user, role, or permission resource not found",
                    "/api/v1/accounts/{userId}", "AUTH_USER_NOT_FOUND");
        }
        if (Set.of("register", "createPermission", "createRole", "updateRole", "deleteRole",
                "deletePermission", "activateAccount", "suspendAccount", "deactivateAccount",
                "assignRole", "replaceUserRoles").contains(methodName)) {
            addErrorResponse(responses, "409",
                    "Conflict with existing unique identifier or invalid account/role state",
                    "/api/v1/auth/register", "AUTH_DATA_CONFLICT");
        }
        if ("login".equals(methodName)) {
            addErrorResponse(responses, "423",
                    "Account temporarily locked after excessive failed login attempts",
                    "/api/v1/auth/login", "AUTH_ACCOUNT_LOCKED");
        }
        if (Set.of("login", "forgotPassword", "resendVerification", "resetPassword").contains(methodName)) {
            addErrorResponse(responses, "429",
                    "Rate limit exceeded for authentication or account recovery endpoint",
                    "/api/v1/auth/login", "AUTH_RATE_LIMIT_EXCEEDED");
        }
        addErrorResponse(responses, "500", "Unexpected internal server error",
                "/api/v1/auth", "AUTH_INTERNAL_ERROR");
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
        Class<?> inner = ResolvableType.forMethodParameter(returnType).resolveGeneric(0);
        return Void.class.equals(inner);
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
                .addProperty("path", new StringSchema().example("/api/v1/auth/login"))
                .addProperty("traceId", new StringSchema().example("trace-id"))
                .addProperty("errorCode", new StringSchema().example("AUTH_INVALID_CREDENTIALS"))
                .addProperty("validationErrors", new Schema<>().type("object").nullable(true)
                        .description("Field-level validation messages present on HTTP 400 validation errors"));

        return new ObjectSchema()
                .name(SCHEMA_ERROR_RESPONSE)
                .description("Standard Kaamio error response envelope")
                .addProperty("isError", new BooleanSchema().example(true))
                .addProperty("message", new StringSchema().example("Invalid credentials"))
                .addProperty("data", new Schema<>().nullable(true).example(null))
                .addProperty("metadata", metadataSchema)
                .required(List.of("isError", "message", "metadata"));
    }
}
