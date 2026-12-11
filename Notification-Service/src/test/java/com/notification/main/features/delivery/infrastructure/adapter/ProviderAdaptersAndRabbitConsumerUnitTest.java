package com.notification.main.features.delivery.infrastructure.adapter;

import com.notification.main.features.delivery.application.port.out.NotificationProviderPort;
import com.notification.main.features.lifecycle.application.service.UpstreamEventDispatcherService;
import com.notification.main.features.lifecycle.infrastructure.messaging.UpstreamEventsRabbitConsumer;
import com.notification.main.features.notification.domain.enums.DeliveryStatus;
import com.notification.main.features.notification.domain.enums.FailureClassification;
import com.notification.main.features.notification.domain.enums.NotificationChannel;
import com.notification.main.infrastructure.config.NotificationProperties;
import com.notification.main.infrastructure.observability.NotificationMetrics;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import tools.jackson.databind.ObjectMapper;

import java.net.SocketTimeoutException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Properties;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ProviderAdaptersAndRabbitConsumerUnitTest {

    @Test
    @SuppressWarnings("unchecked")
    void httpEmailAndSmsAdaptersClassifyResponsesAccuratelyWithoutFakeDelivery() throws Exception {
        NotificationProperties props = new NotificationProperties();
        props.getProviders().getEmail().setApiUrl("https://email-provider.example.test/send");
        props.getProviders().getSms().setApiUrl("https://sms-provider.example.test/send");

        HttpClient httpClient = mock(HttpClient.class);
        HttpResponse<String> accepted202 = mock(HttpResponse.class);
        when(accepted202.statusCode()).thenReturn(202);
        when(accepted202.body()).thenReturn("{\"messageId\":\"msg-acc-202\"}");

        HttpResponse<String> rateLimit429 = mock(HttpResponse.class);
        when(rateLimit429.statusCode()).thenReturn(429);

        HttpResponse<String> auth401 = mock(HttpResponse.class);
        when(auth401.statusCode()).thenReturn(401);

        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenReturn(accepted202)
                .thenReturn(rateLimit429)
                .thenReturn(auth401)
                .thenThrow(new HttpTimeoutException("timed out"));

        HttpEmailProviderAdapter emailAdapter = new HttpEmailProviderAdapter(props, new ObjectMapper(), httpClient);
        HttpSmsProviderAdapter smsAdapter = new HttpSmsProviderAdapter(props, new ObjectMapper(), httpClient);

        NotificationProviderPort.ProviderSendCommand emailCmd = new NotificationProviderPort.ProviderSendCommand(
                UUID.randomUUID(), "NTF-1", "user@example.com", NotificationChannel.EMAIL, "Subj", "Body", "tr-1"
        );
        NotificationProviderPort.ProviderSendCommand smsCmd = new NotificationProviderPort.ProviderSendCommand(
                UUID.randomUUID(), "NTF-2", "+919876543210", NotificationChannel.SMS, null, "Hi", "tr-2"
        );

        NotificationProviderPort.ProviderSendResult acc = emailAdapter.send(emailCmd);
        assertThat(acc.succeeded()).isTrue();
        assertThat(acc.status()).isEqualTo(DeliveryStatus.ACCEPTED); // never claims DELIVERED on HTTP 202
        assertThat(acc.providerReferenceId()).isEqualTo("msg-acc-202");

        NotificationProviderPort.ProviderSendResult rate = smsAdapter.send(smsCmd);
        assertThat(rate.succeeded()).isFalse();
        assertThat(rate.failureClassification()).isEqualTo(FailureClassification.RATE_LIMITED);

        NotificationProviderPort.ProviderSendResult authFail = emailAdapter.send(emailCmd);
        assertThat(authFail.failureClassification()).isEqualTo(FailureClassification.PERMANENT_AUTH_ERROR);

        NotificationProviderPort.ProviderSendResult timeout = smsAdapter.send(smsCmd);
        assertThat(timeout.failureClassification()).isEqualTo(FailureClassification.TIMEOUT);
    }

    @Test
    @SuppressWarnings("unchecked")
    void smtpAdapterClassifiesSuccessAuthAndTimeoutAndRabbitConsumerRoutesPoisonToDlq() {
        NotificationProperties props = new NotificationProperties();
        JavaMailSender mailSender = mock(JavaMailSender.class);
        ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(mailSender);
        when(mailSender.createMimeMessage()).thenReturn(new MimeMessage(Session.getInstance(new Properties())));

        SmtpEmailProviderAdapter smtp = new SmtpEmailProviderAdapter(provider, props);
        NotificationProviderPort.ProviderSendCommand cmd = new NotificationProviderPort.ProviderSendCommand(
                UUID.randomUUID(), "NTF-10", "u@example.com", NotificationChannel.EMAIL, "Hi", "Hello", "t-1"
        );

        NotificationProviderPort.ProviderSendResult ok = smtp.send(cmd);
        assertThat(ok.succeeded()).isTrue();
        assertThat(ok.status()).isEqualTo(DeliveryStatus.SENT);

        doThrow(new MailAuthenticationException("bad creds")).when(mailSender).send(any(MimeMessage.class));
        assertThat(smtp.send(cmd).failureClassification()).isEqualTo(FailureClassification.PERMANENT_AUTH_ERROR);

        doThrow(new MailSendException("timeout", new SocketTimeoutException("read timeout")))
                .when(mailSender).send(any(MimeMessage.class));
        assertThat(smtp.send(cmd).failureClassification()).isEqualTo(FailureClassification.TIMEOUT);

        // Poison RabbitMQ event throws AmqpRejectAndDontRequeueException -> routed to DLQ, increments metric
        UpstreamEventDispatcherService dispatcher = mock(UpstreamEventDispatcherService.class);
        NotificationMetrics metrics = new NotificationMetrics(new SimpleMeterRegistry());
        UpstreamEventsRabbitConsumer consumer = new UpstreamEventsRabbitConsumer(dispatcher, metrics);

        when(dispatcher.processEvent(any(), any(), any(Integer.class), any(), any(), any(), any()))
                .thenThrow(new IllegalArgumentException("bad json"));

        Message malformed = MessageBuilder.withBody("{bad".getBytes(StandardCharsets.UTF_8))
                .setMessageId("evt-bad")
                .setHeader("eventType", "BookingConfirmed")
                .build();

        assertThatThrownBy(() -> consumer.onCoreEvent(malformed))
                .isInstanceOf(AmqpRejectAndDontRequeueException.class);
    }
}
