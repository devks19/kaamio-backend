package com.core.main.infrastructure.config;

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
            "createCategory",
            "createService",
            "createRequest",
            "createBooking",
            "addOrderItem",
            "initiatePayment"
    );

    static {
        SpringDocUtils.getConfig()
                .addRequestWrapperToIgnore(Authentication.class)
                .addAnnotationsToIgnore(AuthenticationPrincipal.class);
    }

    @Bean
    public OpenAPI coreServiceOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Kaamio Core Service API")
                        .version("v1")
                        .description("Service catalog, dynamic pricing engine, service requests, bookings, orders/items, "
                                + "provider discovery & assignment, and payment/refund/webhook orchestration. "
                                + "Accessible via API Gateway either directly under `/api/v1/*` or prefixed under `/api/v1/core/*`.")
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
    public OperationCustomizer coreOperationCustomizer() {
        return (operation, handlerMethod) -> {
            boolean isPublic = "handleWebhook".equals(handlerMethod.getMethod().getName());
            if (isPublic) {
                operation.setSecurity(List.of());
            } else {
                operation.addSecurityItem(new SecurityRequirement().addList(SECURITY_SCHEME_BEARER));
            }
            operation.addExtension("x-gateway-rewrite-prefix", "/api/v1/core");
            appendAuthorizationDocs(operation, handlerMethod, isPublic);
            configureResponses(operation, handlerMethod, isPublic);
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
            sb.append("**Authentication:** Public webhook endpoint authenticated via HMAC signature (`X-Webhook-Signature`).");
        } else if (preAuthorize != null) {
            sb.append("**Authentication & Authorization:** Bearer JWT required (`")
                    .append(preAuthorize.value())
                    .append("`).");
        } else {
            sb.append("**Authentication:** Authenticated Bearer JWT required.");
        }
        operation.setDescription(sb.toString());
    }

    private void configureResponses(Operation operation, HandlerMethod handlerMethod, boolean isPublic) {
        ApiResponses responses = operation.getResponses();
        if (responses == null) {
            responses = new ApiResponses();
            operation.setResponses(responses);
        }

        String methodName = handlerMethod.getMethod().getName();
        if (CREATED_METHODS.contains(methodName) && responses.containsKey("200")) {
            ApiResponse created = responses.remove("200");
            created.setDescription("Resource created successfully");
            responses.putIfAbsent("201", created);
        }

        boolean hasValidatedInput = hasValidParam(handlerMethod);
        boolean hasPathVar = hasPathVariable(handlerMethod);

        if (hasValidatedInput || hasPathVar || Set.of("searchServices", "discoverProviders", "listPayments").contains(methodName)) {
            addErrorResponse(responses, "400",
                    "Validation or domain pricing error (check metadata.validationErrors for field details)",
                    "/api/v1/services", "CORE_VALIDATION_ERROR");
        }
        addErrorResponse(responses, "401",
                isPublic ? "Invalid or missing webhook signature (`INVALID_WEBHOOK_SIGNATURE`)"
                        : "Missing, expired, invalid, or revoked Bearer JWT",
                isPublic ? "/api/v1/payments/webhooks/{provider}" : "/api/v1/orders",
                isPublic ? "INVALID_WEBHOOK_SIGNATURE" : "CORE_UNAUTHORIZED");
        if (!isPublic) {
            addErrorResponse(responses, "403", "Insufficient permissions or ownership denial",
                    "/api/v1/orders", "CORE_FORBIDDEN");
        }
        if (hasPathVar || Set.of("createService", "createRequest", "createBooking", "discoverProviders", "initiatePayment").contains(methodName)) {
            addErrorResponse(responses, "404", "Target service, booking, order, provider, or payment resource not found",
                    "/api/v1/orders/{orderId}", "ORDER_NOT_FOUND");
        }
        if (Set.of("createCategory", "updateCategory", "createService", "updateService", "updateServiceStatus",
                "updatePricing", "createRequest", "patchRequest", "submitRequest",
                "createBooking", "confirmBooking", "cancelBooking",
                "startOrder", "completeOrder", "rejectOrder", "addOrderItem", "updateOrderItem", "removeOrderItem",
                "upsertAvailability", "assignOrder", "reassignOrder", "respondToAssignment",
                "initiatePayment", "reconcilePayment", "cancelPayment", "refundPayment").contains(methodName)) {
            addErrorResponse(responses, "409",
                    "Idempotency conflict, invalid state transition, no eligible provider, or optimistic lock conflict",
                    "/api/v1/bookings", "CORE_DATA_CONFLICT");
        }
        if (Set.of("createBooking", "createRequest", "initiatePayment", "reconcilePayment", "cancelPayment", "refundPayment").contains(methodName)) {
            addErrorResponse(responses, "503", "Upstream service or payment gateway temporarily unavailable",
                    "/api/v1/payments/initiate", "PAYMENT_GATEWAY_UNAVAILABLE");
        }
        addErrorResponse(responses, "500", "Unexpected internal server error",
                "/api/v1/orders", "CORE_INTERNAL_ERROR");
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
                .addProperty("path", new StringSchema().example("/api/v1/bookings"))
                .addProperty("traceId", new StringSchema().example("trace-id"))
                .addProperty("errorCode", new StringSchema().example("BOOKING_UNAVAILABLE"))
                .addProperty("validationErrors", new Schema<>().type("object").nullable(true));

        return new ObjectSchema()
                .name(SCHEMA_ERROR_RESPONSE)
                .description("Standard Kaamio error response envelope")
                .addProperty("isError", new BooleanSchema().example(true))
                .addProperty("message", new StringSchema().example("Requested resource was not found"))
                .addProperty("data", new Schema<>().nullable(true).example(null))
                .addProperty("metadata", metadataSchema)
                .required(List.of("isError", "message", "metadata"));
    }
}
