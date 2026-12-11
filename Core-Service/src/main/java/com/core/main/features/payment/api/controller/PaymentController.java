package com.core.main.features.payment.api.controller;

import com.core.main.features.order.domain.enums.PaymentStatus;
import com.core.main.features.payment.api.dto.request.InitiatePaymentRequest;
import com.core.main.features.payment.api.dto.request.RefundPaymentRequest;
import com.core.main.features.payment.api.dto.response.PaymentResponse;
import com.core.main.features.payment.api.dto.response.PaymentSummaryResponse;
import com.core.main.features.payment.application.service.PaymentService;
import com.core.main.shared.constants.SecurityConstants;
import com.core.main.shared.response.ApiResponse;
import com.core.main.shared.response.ResponseFactory;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/payments")
@RequiredArgsConstructor
@Tag(name = "Payments & Webhooks", description = "Idempotent payment initiation, reconciliation, cancellation, refunds, and signed payment provider webhooks.")
public class PaymentController {

    private final PaymentService paymentService;
    private final ResponseFactory responseFactory;

    @PostMapping("/initiate")
    @PreAuthorize("@authz.isAuthenticatedUser(authentication) or hasAuthority('INTERNAL_SERVICE')")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Initiate order payment", description = "Initiates a server-side payment attempt using authoritative order total without storing raw card data.")
    public ResponseEntity<ApiResponse<PaymentResponse>> initiatePayment(
            @Parameter(description = "Optional idempotency key to avoid duplicate payment intents", example = "pay-order-123")
            @RequestHeader(value = SecurityConstants.HEADER_IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            Authentication authentication,
            @Valid @RequestBody InitiatePaymentRequest body,
            HttpServletRequest request
    ) {
        return responseFactory.created(
                "Payment initiated successfully",
                paymentService.initiatePayment(body, idempotencyKey, authentication),
                request
        );
    }

    @GetMapping
    @PreAuthorize("@authz.isAuthenticatedUser(authentication) or hasAuthority('INTERNAL_SERVICE')")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "List payments (paginated)", description = "Lists payments filtered by order, customer, status, and provider.")
    public ResponseEntity<ApiResponse<List<PaymentSummaryResponse>>> listPayments(
            @Parameter(description = "Filter by order UUID") @RequestParam(required = false) UUID orderId,
            @Parameter(description = "Filter by customer UUID") @RequestParam(required = false) UUID customerId,
            @Parameter(description = "Filter by payment status") @RequestParam(required = false) PaymentStatus status,
            @Parameter(description = "Filter by payment provider key") @RequestParam(required = false) String provider,
            @ParameterObject Pageable pageable,
            Authentication authentication,
            HttpServletRequest request
    ) {
        Page<PaymentSummaryResponse> page = paymentService.listPayments(
                orderId, customerId, status, provider, pageable, authentication
        );
        return responseFactory.paged("Payments retrieved successfully", page, request);
    }

    @GetMapping("/{paymentId}")
    @PreAuthorize("@authz.canAccessPayment(authentication, #paymentId, T(com.core.main.shared.constants.SecurityConstants).PERMISSION_PAYMENT_READ)")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Get payment with ledger transactions", description = "Retrieves payment record and immutable transaction ledger entries.")
    public ResponseEntity<ApiResponse<PaymentResponse>> getPayment(
            @Parameter(description = "Payment UUID") @PathVariable UUID paymentId,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Payment retrieved successfully",
                paymentService.getPayment(paymentId),
                request
        );
    }

    @PostMapping("/{paymentId}/reconcile")
    @PreAuthorize("@authz.hasPermission(authentication, T(com.core.main.shared.constants.SecurityConstants).PERMISSION_PAYMENT_WRITE)")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Reconcile payment status", description = "Queries payment provider gateway outside DB lock and reconciles pending/uncertain payment states.")
    public ResponseEntity<ApiResponse<PaymentResponse>> reconcilePayment(
            @Parameter(description = "Payment UUID") @PathVariable UUID paymentId,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Payment reconciled successfully",
                paymentService.reconcilePayment(paymentId),
                request
        );
    }

    @PostMapping("/{paymentId}/cancel")
    @PreAuthorize("@authz.canAccessPayment(authentication, #paymentId, T(com.core.main.shared.constants.SecurityConstants).PERMISSION_PAYMENT_WRITE)")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Cancel pending payment", description = "Cancels an uncaptured payment attempt.")
    public ResponseEntity<ApiResponse<PaymentResponse>> cancelPayment(
            @Parameter(description = "Payment UUID") @PathVariable UUID paymentId,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Payment cancelled successfully",
                paymentService.cancelPayment(paymentId),
                request
        );
    }

    @PostMapping("/{paymentId}/refund")
    @PreAuthorize("@authz.hasPermission(authentication, T(com.core.main.shared.constants.SecurityConstants).PERMISSION_PAYMENT_REFUND)")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Process payment refund", description = "Initiates an idempotent full or partial refund against a succeeded payment.")
    public ResponseEntity<ApiResponse<PaymentResponse>> refundPayment(
            @Parameter(description = "Payment UUID") @PathVariable UUID paymentId,
            @Parameter(description = "Optional idempotency key for safe refund retries", example = "refund-pay-123")
            @RequestHeader(value = SecurityConstants.HEADER_IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @Valid @RequestBody RefundPaymentRequest body,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Refund processed successfully",
                paymentService.refundPayment(paymentId, body, idempotencyKey),
                request
        );
    }

    @PostMapping("/webhooks/{provider}")
    @Operation(summary = "Receive payment provider webhook", description = "Public webhook receiver verifying HMAC signature (`X-Webhook-Signature`) and enforcing event-ID idempotency.", security = {})
    public ResponseEntity<ApiResponse<Map<String, Object>>> handleWebhook(
            @Parameter(description = "Configured payment provider identifier", example = "MOCK_PAY") @PathVariable String provider,
            @Parameter(description = "HMAC-SHA256 webhook signature header", required = true)
            @RequestHeader(value = SecurityConstants.HEADER_WEBHOOK_SIGNATURE, required = false) String signature,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    description = "Raw provider JSON webhook payload signed via X-Webhook-Signature",
                    required = true,
                    content = @Content(examples = @ExampleObject(value = "{\"eventId\":\"evt_123\",\"providerPaymentId\":\"prov_456\",\"status\":\"SUCCEEDED\"}"))
            )
            @RequestBody String rawPayload,
            HttpServletRequest request
    ) {
        boolean processed = paymentService.processWebhook(provider, rawPayload, signature);
        return responseFactory.ok(
                processed ? "Webhook processed successfully" : "Duplicate webhook acknowledged idempotently",
                Map.of("provider", provider, "processed", processed),
                request
        );
    }
}
