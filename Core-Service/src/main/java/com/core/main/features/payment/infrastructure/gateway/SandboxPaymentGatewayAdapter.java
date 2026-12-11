package com.core.main.features.payment.infrastructure.gateway;

import com.core.main.features.order.domain.enums.PaymentStatus;
import com.core.main.features.payment.application.port.out.PaymentGatewayPort;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Controlled development/test gateway adapter when app.core.payment.mock-enabled=true.
 * Initiates payments in PENDING (never blindly SUCCEEDED) unless explicitly simulated in tests.
 */
@Component
@ConditionalOnProperty(name = "app.core.payment.mock-enabled", havingValue = "true", matchIfMissing = true)
public class SandboxPaymentGatewayAdapter implements PaymentGatewayPort {

    private final ConcurrentHashMap<String, PaymentStatus> simulatedStatuses = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, String> forceNextInitiationMode = new ConcurrentHashMap<>();

    @Override
    public GatewayInitiationResult initiatePayment(PaymentInitiationCommand command) {
        String mode = forceNextInitiationMode.remove(command.orderId());
        if ("TIMEOUT".equals(mode)) {
            return new GatewayInitiationResult(true, false, null, PaymentStatus.REQUIRES_RECONCILIATION,
                    "Simulated gateway timeout; pending reconciliation");
        }
        if ("DECLINED".equals(mode)) {
            return new GatewayInitiationResult(false, true, null, PaymentStatus.FAILED,
                    "Simulated gateway decline");
        }
        String providerPaymentId = "sbx_" + UUID.randomUUID().toString().replace("-", "").substring(0, 18);
        simulatedStatuses.put(providerPaymentId, PaymentStatus.PENDING);
        return new GatewayInitiationResult(false, false, providerPaymentId, PaymentStatus.PENDING,
                "Sandbox checkout initiated; awaiting signed webhook or reconciliation");
    }

    @Override
    public GatewayStatusResult fetchPaymentStatus(String provider, String providerPaymentId) {
        if (providerPaymentId == null || providerPaymentId.isBlank()) {
            return new GatewayStatusResult(true, null, PaymentStatus.REQUIRES_RECONCILIATION,
                    "Missing provider payment reference; manual reconciliation required");
        }
        PaymentStatus status = simulatedStatuses.getOrDefault(providerPaymentId, PaymentStatus.REQUIRES_RECONCILIATION);
        return new GatewayStatusResult(status == PaymentStatus.REQUIRES_RECONCILIATION, providerPaymentId, status,
                "Queried sandbox provider status");
    }

    @Override
    public GatewayRefundResult initiateRefund(String provider, String providerPaymentId, BigDecimal amount, String currency, String idempotencyKey) {
        String ref = "sbx_ref_" + UUID.randomUUID().toString().replace("-", "").substring(0, 14);
        return new GatewayRefundResult(false, true, ref, "Sandbox refund completed");
    }

    @Override
    public void cancelPayment(String provider, String providerPaymentId) {
        if (providerPaymentId != null) {
            simulatedStatuses.put(providerPaymentId, PaymentStatus.CANCELLED);
        }
    }

    public void forceNextInitiationForOrder(UUID orderId, String mode) {
        forceNextInitiationMode.put(orderId, mode);
    }

    public void setSimulatedStatus(String providerPaymentId, PaymentStatus status) {
        simulatedStatuses.put(providerPaymentId, status);
    }
}
