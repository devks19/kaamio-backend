package com.user.main.infrastructure.config;

import com.user.main.shared.constants.MessagingConstants;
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
@ConditionalOnProperty(name = "app.user.messaging.enabled", havingValue = "true")
public class RabbitMqConfig {

    public static final String USER_AUTH_ACCOUNT_QUEUE = "kaamio.user.auth.account.queue";
    public static final String USER_AUTH_ACCOUNT_DLQ = "kaamio.user.auth.account.dlq";
    public static final String USER_AUTH_PERMS_QUEUE = "kaamio.user.auth.permissions.queue";
    public static final String USER_AUTH_PERMS_DLQ = "kaamio.user.auth.permissions.dlq";

    @Bean
    public TopicExchange authEventsExchange(UserProperties properties) {
        return new TopicExchange(properties.getMessaging().getAuthExchange(), true, false);
    }

    @Bean
    public TopicExchange userEventsExchange(UserProperties properties) {
        return new TopicExchange(properties.getMessaging().getUserExchange(), true, false);
    }

    @Bean
    public DirectExchange userDeadLetterExchange(UserProperties properties) {
        return new DirectExchange(properties.getMessaging().getUserDlxExchange(), true, false);
    }

    @Bean
    public Queue userAuthAccountQueue(UserProperties properties) {
        return QueueBuilder.durable(USER_AUTH_ACCOUNT_QUEUE)
                .deadLetterExchange(properties.getMessaging().getUserDlxExchange())
                .deadLetterRoutingKey(USER_AUTH_ACCOUNT_DLQ)
                .build();
    }

    @Bean
    public Queue userAuthAccountDlq() {
        return QueueBuilder.durable(USER_AUTH_ACCOUNT_DLQ).build();
    }

    @Bean
    public Queue userAuthPermsQueue(UserProperties properties) {
        return QueueBuilder.durable(USER_AUTH_PERMS_QUEUE)
                .deadLetterExchange(properties.getMessaging().getUserDlxExchange())
                .deadLetterRoutingKey(USER_AUTH_PERMS_DLQ)
                .build();
    }

    @Bean
    public Queue userAuthPermsDlq() {
        return QueueBuilder.durable(USER_AUTH_PERMS_DLQ).build();
    }

    @Bean
    public Binding accountRegisteredBinding(Queue userAuthAccountQueue, TopicExchange authEventsExchange) {
        return BindingBuilder.bind(userAuthAccountQueue)
                .to(authEventsExchange)
                .with(MessagingConstants.ROUTING_ACCOUNT_REGISTERED);
    }

    @Bean
    public Binding accountStatusChangedBinding(Queue userAuthAccountQueue, TopicExchange authEventsExchange) {
        return BindingBuilder.bind(userAuthAccountQueue)
                .to(authEventsExchange)
                .with(MessagingConstants.ROUTING_ACCOUNT_STATUS_CHANGED);
    }

    @Bean
    public Binding accountDeletedBinding(Queue userAuthAccountQueue, TopicExchange authEventsExchange) {
        return BindingBuilder.bind(userAuthAccountQueue)
                .to(authEventsExchange)
                .with(MessagingConstants.ROUTING_ACCOUNT_DELETED);
    }

    @Bean
    public Binding permissionsInvalidatedBinding(Queue userAuthPermsQueue, TopicExchange authEventsExchange) {
        return BindingBuilder.bind(userAuthPermsQueue)
                .to(authEventsExchange)
                .with(MessagingConstants.ROUTING_PERMISSIONS_INVALIDATED);
    }

    @Bean
    public Binding userAuthAccountDlqBinding(Queue userAuthAccountDlq, DirectExchange userDeadLetterExchange) {
        return BindingBuilder.bind(userAuthAccountDlq)
                .to(userDeadLetterExchange)
                .with(USER_AUTH_ACCOUNT_DLQ);
    }

    @Bean
    public Binding userAuthPermsDlqBinding(Queue userAuthPermsDlq, DirectExchange userDeadLetterExchange) {
        return BindingBuilder.bind(userAuthPermsDlq)
                .to(userDeadLetterExchange)
                .with(USER_AUTH_PERMS_DLQ);
    }
}
