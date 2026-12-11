package com.customer.main.infrastructure.config;

import com.customer.main.shared.constants.MessagingConstants;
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
@ConditionalOnProperty(name = "app.customer.messaging.enabled", havingValue = "true")
public class RabbitMqConfig {

    public static final String CUST_AUTH_ACCOUNT_QUEUE = "kaamio.customer.auth.account.queue";
    public static final String CUST_AUTH_ACCOUNT_DLQ = "kaamio.customer.auth.account.dlq";
    public static final String CUST_AUTH_PERMS_QUEUE = "kaamio.customer.auth.permissions.queue";
    public static final String CUST_AUTH_PERMS_DLQ = "kaamio.customer.auth.permissions.dlq";
    public static final String CUST_USER_PROFILE_QUEUE = "kaamio.customer.user.profile.queue";
    public static final String CUST_USER_PROFILE_DLQ = "kaamio.customer.user.profile.dlq";

    @Bean
    public TopicExchange authEventsExchange(CustomerProperties properties) {
        return new TopicExchange(properties.getMessaging().getAuthExchange(), true, false);
    }

    @Bean
    public TopicExchange userEventsExchange(CustomerProperties properties) {
        return new TopicExchange(properties.getMessaging().getUserExchange(), true, false);
    }

    @Bean
    public TopicExchange customerEventsExchange(CustomerProperties properties) {
        return new TopicExchange(properties.getMessaging().getCustomerExchange(), true, false);
    }

    @Bean
    public DirectExchange customerDeadLetterExchange(CustomerProperties properties) {
        return new DirectExchange(properties.getMessaging().getCustomerDlxExchange(), true, false);
    }

    @Bean
    public Queue customerAuthAccountQueue(CustomerProperties properties) {
        return QueueBuilder.durable(CUST_AUTH_ACCOUNT_QUEUE)
                .deadLetterExchange(properties.getMessaging().getCustomerDlxExchange())
                .deadLetterRoutingKey(CUST_AUTH_ACCOUNT_DLQ)
                .build();
    }

    @Bean
    public Queue customerAuthAccountDlq() {
        return QueueBuilder.durable(CUST_AUTH_ACCOUNT_DLQ).build();
    }

    @Bean
    public Queue customerAuthPermsQueue(CustomerProperties properties) {
        return QueueBuilder.durable(CUST_AUTH_PERMS_QUEUE)
                .deadLetterExchange(properties.getMessaging().getCustomerDlxExchange())
                .deadLetterRoutingKey(CUST_AUTH_PERMS_DLQ)
                .build();
    }

    @Bean
    public Queue customerAuthPermsDlq() {
        return QueueBuilder.durable(CUST_AUTH_PERMS_DLQ).build();
    }

    @Bean
    public Queue customerUserProfileQueue(CustomerProperties properties) {
        return QueueBuilder.durable(CUST_USER_PROFILE_QUEUE)
                .deadLetterExchange(properties.getMessaging().getCustomerDlxExchange())
                .deadLetterRoutingKey(CUST_USER_PROFILE_DLQ)
                .build();
    }

    @Bean
    public Queue customerUserProfileDlq() {
        return QueueBuilder.durable(CUST_USER_PROFILE_DLQ).build();
    }

    @Bean
    public Binding authAccountStatusChangedBinding(Queue customerAuthAccountQueue, TopicExchange authEventsExchange) {
        return BindingBuilder.bind(customerAuthAccountQueue)
                .to(authEventsExchange)
                .with(MessagingConstants.ROUTING_AUTH_ACCOUNT_STATUS_CHANGED);
    }

    @Bean
    public Binding authAccountDeletedBinding(Queue customerAuthAccountQueue, TopicExchange authEventsExchange) {
        return BindingBuilder.bind(customerAuthAccountQueue)
                .to(authEventsExchange)
                .with(MessagingConstants.ROUTING_AUTH_ACCOUNT_DELETED);
    }

    @Bean
    public Binding authPermissionsInvalidatedBinding(Queue customerAuthPermsQueue, TopicExchange authEventsExchange) {
        return BindingBuilder.bind(customerAuthPermsQueue)
                .to(authEventsExchange)
                .with(MessagingConstants.ROUTING_AUTH_PERMISSIONS_INVALIDATED);
    }

    @Bean
    public Binding userProfileUpdatedBinding(Queue customerUserProfileQueue, TopicExchange userEventsExchange) {
        return BindingBuilder.bind(customerUserProfileQueue)
                .to(userEventsExchange)
                .with(MessagingConstants.ROUTING_USER_PROFILE_UPDATED);
    }

    @Bean
    public Binding userProfileDeactivatedBinding(Queue customerUserProfileQueue, TopicExchange userEventsExchange) {
        return BindingBuilder.bind(customerUserProfileQueue)
                .to(userEventsExchange)
                .with(MessagingConstants.ROUTING_USER_PROFILE_DEACTIVATED);
    }

    @Bean
    public Binding customerAuthAccountDlqBinding(Queue customerAuthAccountDlq, DirectExchange customerDeadLetterExchange) {
        return BindingBuilder.bind(customerAuthAccountDlq)
                .to(customerDeadLetterExchange)
                .with(CUST_AUTH_ACCOUNT_DLQ);
    }

    @Bean
    public Binding customerAuthPermsDlqBinding(Queue customerAuthPermsDlq, DirectExchange customerDeadLetterExchange) {
        return BindingBuilder.bind(customerAuthPermsDlq)
                .to(customerDeadLetterExchange)
                .with(CUST_AUTH_PERMS_DLQ);
    }

    @Bean
    public Binding customerUserProfileDlqBinding(Queue customerUserProfileDlq, DirectExchange customerDeadLetterExchange) {
        return BindingBuilder.bind(customerUserProfileDlq)
                .to(customerDeadLetterExchange)
                .with(CUST_USER_PROFILE_DLQ);
    }
}
