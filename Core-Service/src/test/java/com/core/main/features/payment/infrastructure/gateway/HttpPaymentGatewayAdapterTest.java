package com.core.main.features.payment.infrastructure.gateway;

import com.core.main.features.order.domain.enums.PaymentStatus;
import com.core.main.features.payment.application.port.out.PaymentGatewayPort;
import com.core.main.infrastructure.config.CoreProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class HttpPaymentGatewayAdapterTest {

    @Mock
    private HttpClient httpClient;

    private HttpPaymentGatewayAdapter adapter;

    @BeforeEach
    void setUp() {
        CoreProperties props = new CoreProperties();
        props.getPayment().setMockEnabled(false);
        props.getPayment().setGatewayBaseUrl("https://payments.example.test");
        props.getPayment().setGatewayApiKey("gw-api-key");
        props.getPayment().setGatewayTimeoutMs(600);
        adapter = new HttpPaymentGatewayAdapter(props, new ObjectMapper(), httpClient);
    }

    @Test
    @SuppressWarnings("unchecked")
    void handlesGatewaySuccessTimeoutUncertainAndReconciliation() throws Exception {
        HttpResponse<String> initResp = mock(HttpResponse.class);
        when(initResp.statusCode()).thenReturn(200);
        when(initResp.body()).thenReturn("{\"providerPaymentId\":\"ext_999\"}");

        HttpResponse<String> statusResp = mock(HttpResponse.class);
        when(statusResp.statusCode()).thenReturn(200);
        when(statusResp.body()).thenReturn("{\"status\":\"SUCCEEDED\"}");

        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenReturn(initResp, statusResp);

        PaymentGatewayPort.GatewayInitiationResult initiated = adapter.initiatePayment(
                new PaymentGatewayPort.PaymentInitiationCommand(
                        UUID.randomUUID(), UUID.randomUUID(), "PAY-00001", "STRIPE",
                        new BigDecimal("500.00"), "INR", "idem-1"
                )
        );
        assertThat(initiated.uncertainTimeout()).isFalse();
        assertThat(initiated.status()).isEqualTo(PaymentStatus.PENDING);
        assertThat(initiated.providerPaymentId()).isEqualTo("ext_999");

        PaymentGatewayPort.GatewayStatusResult reconciled = adapter.fetchPaymentStatus("STRIPE", "ext_999");
        assertThat(reconciled.uncertain()).isFalse();
        assertThat(reconciled.authoritativeStatus()).isEqualTo(PaymentStatus.SUCCEEDED);

        ArgumentCaptor<HttpRequest> requestCaptor = ArgumentCaptor.forClass(HttpRequest.class);
        verify(httpClient, times(2)).send(requestCaptor.capture(), any());
        assertThat(requestCaptor.getAllValues().get(0).uri().toString()).isEqualTo("https://payments.example.test/payments");
        assertThat(requestCaptor.getAllValues().get(0).headers().firstValue("Authorization"))
                .contains("Bearer gw-api-key");
        assertThat(requestCaptor.getAllValues().get(1).uri().toString())
                .isEqualTo("https://payments.example.test/payments/ext_999");
    }

    @Test
    @SuppressWarnings("unchecked")
    void marksPaymentRequiresReconciliationWhenGatewayTimesOutAndDeclinedWhen422() throws Exception {
        HttpResponse<String> declineResp = mock(HttpResponse.class);
        when(declineResp.statusCode()).thenReturn(422);

        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenThrow(new HttpTimeoutException("read timed out"))
                .thenReturn(declineResp);

        PaymentGatewayPort.GatewayInitiationResult timedOut = adapter.initiatePayment(
                new PaymentGatewayPort.PaymentInitiationCommand(
                        UUID.randomUUID(), UUID.randomUUID(), "PAY-00002", "STRIPE",
                        new BigDecimal("500.00"), "INR", "idem-timeout"
                )
        );
        assertThat(timedOut.uncertainTimeout()).isTrue();
        assertThat(timedOut.declined()).isFalse();
        assertThat(timedOut.status()).isEqualTo(PaymentStatus.REQUIRES_RECONCILIATION);

        PaymentGatewayPort.GatewayInitiationResult declined = adapter.initiatePayment(
                new PaymentGatewayPort.PaymentInitiationCommand(
                        UUID.randomUUID(), UUID.randomUUID(), "PAY-00003", "STRIPE",
                        new BigDecimal("500.00"), "INR", "idem-declined"
                )
        );
        assertThat(declined.uncertainTimeout()).isFalse();
        assertThat(declined.declined()).isTrue();
        assertThat(declined.status()).isEqualTo(PaymentStatus.FAILED);
    }
}
