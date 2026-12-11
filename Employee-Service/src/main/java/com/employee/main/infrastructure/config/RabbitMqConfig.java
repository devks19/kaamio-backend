package com.employee.main.infrastructure.config;

import com.employee.main.shared.constants.MessagingConstants;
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
@ConditionalOnProperty(name = "app.employee.messaging.enabled", havingValue = "true")
public class RabbitMqConfig {

    public static final String EMP_AUTH_ACCOUNT_QUEUE = "kaamio.employee.auth.account.queue";
    public static final String EMP_AUTH_ACCOUNT_DLQ = "kaamio.employee.auth.account.dlq";
    public static final String EMP_AUTH_PERMS_QUEUE = "kaamio.employee.auth.permissions.queue";
    public static final String EMP_AUTH_PERMS_DLQ = "kaamio.employee.auth.permissions.dlq";
    public static final String EMP_USER_PROFILE_QUEUE = "kaamio.employee.user.profile.queue";
    public static final String EMP_USER_PROFILE_DLQ = "kaamio.employee.user.profile.dlq";

    @Bean
    public TopicExchange authEventsExchange(EmployeeProperties properties) {
        return new TopicExchange(properties.getMessaging().getAuthExchange(), true, false);
    }

    @Bean
    public TopicExchange userEventsExchange(EmployeeProperties properties) {
        return new TopicExchange(properties.getMessaging().getUserExchange(), true, false);
    }

    @Bean
    public TopicExchange employeeEventsExchange(EmployeeProperties properties) {
        return new TopicExchange(properties.getMessaging().getEmployeeExchange(), true, false);
    }

    @Bean
    public DirectExchange employeeDeadLetterExchange(EmployeeProperties properties) {
        return new DirectExchange(properties.getMessaging().getEmployeeDlxExchange(), true, false);
    }

    @Bean
    public Queue employeeAuthAccountQueue(EmployeeProperties properties) {
        return QueueBuilder.durable(EMP_AUTH_ACCOUNT_QUEUE)
                .deadLetterExchange(properties.getMessaging().getEmployeeDlxExchange())
                .deadLetterRoutingKey(EMP_AUTH_ACCOUNT_DLQ)
                .build();
    }

    @Bean
    public Queue employeeAuthAccountDlq() {
        return QueueBuilder.durable(EMP_AUTH_ACCOUNT_DLQ).build();
    }

    @Bean
    public Queue employeeAuthPermsQueue(EmployeeProperties properties) {
        return QueueBuilder.durable(EMP_AUTH_PERMS_QUEUE)
                .deadLetterExchange(properties.getMessaging().getEmployeeDlxExchange())
                .deadLetterRoutingKey(EMP_AUTH_PERMS_DLQ)
                .build();
    }

    @Bean
    public Queue employeeAuthPermsDlq() {
        return QueueBuilder.durable(EMP_AUTH_PERMS_DLQ).build();
    }

    @Bean
    public Queue employeeUserProfileQueue(EmployeeProperties properties) {
        return QueueBuilder.durable(EMP_USER_PROFILE_QUEUE)
                .deadLetterExchange(properties.getMessaging().getEmployeeDlxExchange())
                .deadLetterRoutingKey(EMP_USER_PROFILE_DLQ)
                .build();
    }

    @Bean
    public Queue employeeUserProfileDlq() {
        return QueueBuilder.durable(EMP_USER_PROFILE_DLQ).build();
    }

    @Bean
    public Binding authAccountStatusChangedBinding(Queue employeeAuthAccountQueue, TopicExchange authEventsExchange) {
        return BindingBuilder.bind(employeeAuthAccountQueue)
                .to(authEventsExchange)
                .with(MessagingConstants.ROUTING_AUTH_ACCOUNT_STATUS_CHANGED);
    }

    @Bean
    public Binding authAccountDeletedBinding(Queue employeeAuthAccountQueue, TopicExchange authEventsExchange) {
        return BindingBuilder.bind(employeeAuthAccountQueue)
                .to(authEventsExchange)
                .with(MessagingConstants.ROUTING_AUTH_ACCOUNT_DELETED);
    }

    @Bean
    public Binding authPermissionsInvalidatedBinding(Queue employeeAuthPermsQueue, TopicExchange authEventsExchange) {
        return BindingBuilder.bind(employeeAuthPermsQueue)
                .to(authEventsExchange)
                .with(MessagingConstants.ROUTING_AUTH_PERMISSIONS_INVALIDATED);
    }

    @Bean
    public Binding userProfileUpdatedBinding(Queue employeeUserProfileQueue, TopicExchange userEventsExchange) {
        return BindingBuilder.bind(employeeUserProfileQueue)
                .to(userEventsExchange)
                .with(MessagingConstants.ROUTING_USER_PROFILE_UPDATED);
    }

    @Bean
    public Binding userProfileDeactivatedBinding(Queue employeeUserProfileQueue, TopicExchange userEventsExchange) {
        return BindingBuilder.bind(employeeUserProfileQueue)
                .to(userEventsExchange)
                .with(MessagingConstants.ROUTING_USER_PROFILE_DEACTIVATED);
    }

    @Bean
    public Binding employeeAuthAccountDlqBinding(Queue employeeAuthAccountDlq, DirectExchange employeeDeadLetterExchange) {
        return BindingBuilder.bind(employeeAuthAccountDlq)
                .to(employeeDeadLetterExchange)
                .with(EMP_AUTH_ACCOUNT_DLQ);
    }

    @Bean
    public Binding employeeAuthPermsDlqBinding(Queue employeeAuthPermsDlq, DirectExchange employeeDeadLetterExchange) {
        return BindingBuilder.bind(employeeAuthPermsDlq)
                .to(employeeDeadLetterExchange)
                .with(EMP_AUTH_PERMS_DLQ);
    }

    @Bean
    public Binding employeeUserProfileDlqBinding(Queue employeeUserProfileDlq, DirectExchange employeeDeadLetterExchange) {
        return BindingBuilder.bind(employeeUserProfileDlq)
                .to(employeeDeadLetterExchange)
                .with(EMP_USER_PROFILE_DLQ);
    }
}
