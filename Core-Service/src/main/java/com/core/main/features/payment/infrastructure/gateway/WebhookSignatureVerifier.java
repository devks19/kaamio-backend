package com.core.main.features.payment.infrastructure.gateway;

import com.core.main.infrastructure.config.CoreProperties;
import com.core.main.shared.exception.ErrorCode;
import com.core.main.shared.exception.TokenException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Locale;

/**
 * Constant-time HMAC-SHA256 webhook signature validator preventing forged gateway callbacks.
 */
@Component
@RequiredArgsConstructor
public class WebhookSignatureVerifier {

    private final CoreProperties coreProperties;

    public void verifyOrThrow(String provider, String rawPayload, String presentedSignature) {
        if (presentedSignature == null || presentedSignature.isBlank()) {
            throw new TokenException(ErrorCode.INVALID_WEBHOOK_SIGNATURE, "Webhook signature header is missing");
        }
        String normalizedProvider = provider.trim().toLowerCase(Locale.ROOT);
        String secret = coreProperties.getPayment().getWebhookSecrets().get(normalizedProvider);
        if (secret == null || secret.isBlank()) {
            throw new TokenException(
                    ErrorCode.INVALID_WEBHOOK_SIGNATURE,
                    "Webhook verification is not configured for provider " + provider
            );
        }

        String expected = computeHmacSha256Hex(secret, rawPayload != null ? rawPayload : "");
        String cleanedPresented = presentedSignature.trim().toLowerCase(Locale.ROOT);
        if (cleanedPresented.startsWith("sha256=")) {
            cleanedPresented = cleanedPresented.substring(7);
        }

        if (!MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                cleanedPresented.getBytes(StandardCharsets.UTF_8))) {
            throw new TokenException(ErrorCode.INVALID_WEBHOOK_SIGNATURE, "Webhook signature verification failed");
        }
    }

    public static String computeHmacSha256Hex(String secret, String payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] rawHmac = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(rawHmac);
        } catch (Exception ex) {
            throw new IllegalStateException("Unable to compute webhook HMAC", ex);
        }
    }
}
