package com.auth.main.infrastructure.config;

import com.auth.main.shared.constants.MessagingConstants;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConditionalOnProperty(name = "app.auth.messaging.enabled", havingValue = "true")
public class RabbitMqConfig {

    public static final String ACCOUNT_REGISTERED_QUEUE = "kaamio.auth.account.registered.queue";
    public static final String EMAIL_VERIFICATION_QUEUE = "kaamio.auth.email.verification.queue";
    public static final String PASSWORD_RESET_QUEUE = "kaamio.auth.password.reset.queue";
    public static final String ACCOUNT_STATUS_QUEUE = "kaamio.auth.account.status.queue";

    public static final String ACCOUNT_REGISTERED_DLQ = "kaamio.auth.account.registered.dlq";
    public static final String EMAIL_VERIFICATION_DLQ = "kaamio.auth.email.verification.dlq";
    public static final String PASSWORD_RESET_DLQ = "kaamio.auth.password.reset.dlq";
    public static final String ACCOUNT_STATUS_DLQ = "kaamio.auth.account.status.dlq";

    @Bean
    public TopicExchange authEventsExchange(AuthProperties properties) {
        return new TopicExchange(properties.getMessaging().getExchange(), true, false);
    }

    @Bean
    public DirectExchange authDeadLetterExchange(AuthProperties properties) {
        return new DirectExchange(properties.getMessaging().getDlxExchange(), true, false);
    }

    @Bean
    public Queue accountRegisteredQueue(AuthProperties properties) {
        return QueueBuilder.durable(ACCOUNT_REGISTERED_QUEUE)
                .deadLetterExchange(properties.getMessaging().getDlxExchange())
                .deadLetterRoutingKey(ACCOUNT_REGISTERED_DLQ)
                .build();
    }

    @Bean
    public Queue emailVerificationQueue(AuthProperties properties) {
        return QueueBuilder.durable(EMAIL_VERIFICATION_QUEUE)
                .deadLetterExchange(properties.getMessaging().getDlxExchange())
                .deadLetterRoutingKey(EMAIL_VERIFICATION_DLQ)
                .build();
    }

    @Bean
    public Queue passwordResetQueue(AuthProperties properties) {
        return QueueBuilder.durable(PASSWORD_RESET_QUEUE)
                .deadLetterExchange(properties.getMessaging().getDlxExchange())
                .deadLetterRoutingKey(PASSWORD_RESET_DLQ)
                .build();
    }

    @Bean
    public Queue accountStatusQueue(AuthProperties properties) {
        return QueueBuilder.durable(ACCOUNT_STATUS_QUEUE)
                .deadLetterExchange(properties.getMessaging().getDlxExchange())
                .deadLetterRoutingKey(ACCOUNT_STATUS_DLQ)
                .build();
    }

    @Bean
    public Queue accountRegisteredDlq() {
        return QueueBuilder.durable(ACCOUNT_REGISTERED_DLQ).build();
    }

    @Bean
    public Queue emailVerificationDlq() {
        return QueueBuilder.durable(EMAIL_VERIFICATION_DLQ).build();
    }

    @Bean
    public Queue passwordResetDlq() {
        return QueueBuilder.durable(PASSWORD_RESET_DLQ).build();
    }

    @Bean
    public Queue accountStatusDlq() {
        return QueueBuilder.durable(ACCOUNT_STATUS_DLQ).build();
    }

    @Bean
    public Binding accountRegisteredBinding(Queue accountRegisteredQueue, TopicExchange authEventsExchange) {
        return BindingBuilder.bind(accountRegisteredQueue)
                .to(authEventsExchange)
                .with(MessagingConstants.ROUTING_ACCOUNT_REGISTERED);
    }

    @Bean
    public Binding emailVerificationBinding(Queue emailVerificationQueue, TopicExchange authEventsExchange) {
        return BindingBuilder.bind(emailVerificationQueue)
                .to(authEventsExchange)
                .with(MessagingConstants.ROUTING_EMAIL_VERIFICATION);
    }

    @Bean
    public Binding passwordResetBinding(Queue passwordResetQueue, TopicExchange authEventsExchange) {
        return BindingBuilder.bind(passwordResetQueue)
                .to(authEventsExchange)
                .with(MessagingConstants.ROUTING_PASSWORD_RESET);
    }

    @Bean
    public Binding accountStatusBinding(Queue accountStatusQueue, TopicExchange authEventsExchange) {
        return BindingBuilder.bind(accountStatusQueue)
                .to(authEventsExchange)
                .with(MessagingConstants.ROUTING_ACCOUNT_STATUS_CHANGED);
    }

    @Bean
    public Binding accountRegisteredDlqBinding(Queue accountRegisteredDlq, DirectExchange authDeadLetterExchange) {
        return BindingBuilder.bind(accountRegisteredDlq)
                .to(authDeadLetterExchange)
                .with(ACCOUNT_REGISTERED_DLQ);
    }

    @Bean
    public Binding emailVerificationDlqBinding(Queue emailVerificationDlq, DirectExchange authDeadLetterExchange) {
        return BindingBuilder.bind(emailVerificationDlq)
                .to(authDeadLetterExchange)
                .with(EMAIL_VERIFICATION_DLQ);
    }

    @Bean
    public Binding passwordResetDlqBinding(Queue passwordResetDlq, DirectExchange authDeadLetterExchange) {
        return BindingBuilder.bind(passwordResetDlq)
                .to(authDeadLetterExchange)
                .with(PASSWORD_RESET_DLQ);
    }

    @Bean
    public Binding accountStatusDlqBinding(Queue accountStatusDlq, DirectExchange authDeadLetterExchange) {
        return BindingBuilder.bind(accountStatusDlq)
                .to(authDeadLetterExchange)
                .with(ACCOUNT_STATUS_DLQ);
    }
}
