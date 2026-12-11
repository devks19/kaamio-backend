package com.core.main.infrastructure.config;

import com.core.main.shared.constants.MessagingConstants;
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
@ConditionalOnProperty(name = "app.core.messaging.enabled", havingValue = "true")
public class RabbitMqConfig {

    public static final String CORE_AUTH_EVENTS_QUEUE = "kaamio.core.auth.events.queue";
    public static final String CORE_AUTH_EVENTS_DLQ = "kaamio.core.auth.events.dlq";
    public static final String CORE_EMPLOYEE_EVENTS_QUEUE = "kaamio.core.employee.events.queue";
    public static final String CORE_EMPLOYEE_EVENTS_DLQ = "kaamio.core.employee.events.dlq";
    public static final String CORE_CUSTOMER_EVENTS_QUEUE = "kaamio.core.customer.events.queue";
    public static final String CORE_CUSTOMER_EVENTS_DLQ = "kaamio.core.customer.events.dlq";

    @Bean
    public TopicExchange authEventsExchange(CoreProperties properties) {
        return new TopicExchange(properties.getMessaging().getAuthExchange(), true, false);
    }

    @Bean
    public TopicExchange employeeEventsExchange(CoreProperties properties) {
        return new TopicExchange(properties.getMessaging().getEmployeeExchange(), true, false);
    }

    @Bean
    public TopicExchange customerEventsExchange(CoreProperties properties) {
        return new TopicExchange(properties.getMessaging().getCustomerExchange(), true, false);
    }

    @Bean
    public TopicExchange coreEventsExchange(CoreProperties properties) {
        return new TopicExchange(properties.getMessaging().getCoreExchange(), true, false);
    }

    @Bean
    public DirectExchange coreDeadLetterExchange(CoreProperties properties) {
        return new DirectExchange(properties.getMessaging().getCoreDlxExchange(), true, false);
    }

    @Bean
    public Queue coreAuthQueue(CoreProperties properties) {
        return QueueBuilder.durable(CORE_AUTH_EVENTS_QUEUE)
                .deadLetterExchange(properties.getMessaging().getCoreDlxExchange())
                .deadLetterRoutingKey(CORE_AUTH_EVENTS_DLQ)
                .build();
    }

    @Bean
    public Queue coreAuthDlq() {
        return QueueBuilder.durable(CORE_AUTH_EVENTS_DLQ).build();
    }

    @Bean
    public Queue coreEmployeeQueue(CoreProperties properties) {
        return QueueBuilder.durable(CORE_EMPLOYEE_EVENTS_QUEUE)
                .deadLetterExchange(properties.getMessaging().getCoreDlxExchange())
                .deadLetterRoutingKey(CORE_EMPLOYEE_EVENTS_DLQ)
                .build();
    }

    @Bean
    public Queue coreEmployeeDlq() {
        return QueueBuilder.durable(CORE_EMPLOYEE_EVENTS_DLQ).build();
    }

    @Bean
    public Queue coreCustomerQueue(CoreProperties properties) {
        return QueueBuilder.durable(CORE_CUSTOMER_EVENTS_QUEUE)
                .deadLetterExchange(properties.getMessaging().getCoreDlxExchange())
                .deadLetterRoutingKey(CORE_CUSTOMER_EVENTS_DLQ)
                .build();
    }

    @Bean
    public Queue coreCustomerDlq() {
        return QueueBuilder.durable(CORE_CUSTOMER_EVENTS_DLQ).build();
    }

    @Bean
    public Binding authStatusBinding(Queue coreAuthQueue, TopicExchange authEventsExchange) {
        return BindingBuilder.bind(coreAuthQueue).to(authEventsExchange).with(MessagingConstants.ROUTING_AUTH_ACCOUNT_STATUS_CHANGED);
    }

    @Bean
    public Binding authDeletedBinding(Queue coreAuthQueue, TopicExchange authEventsExchange) {
        return BindingBuilder.bind(coreAuthQueue).to(authEventsExchange).with(MessagingConstants.ROUTING_AUTH_ACCOUNT_DELETED);
    }

    @Bean
    public Binding authPermsBinding(Queue coreAuthQueue, TopicExchange authEventsExchange) {
        return BindingBuilder.bind(coreAuthQueue).to(authEventsExchange).with(MessagingConstants.ROUTING_AUTH_PERMISSIONS_INVALIDATED);
    }

    @Bean
    public Binding employeeAllBinding(Queue coreEmployeeQueue, TopicExchange employeeEventsExchange) {
        return BindingBuilder.bind(coreEmployeeQueue).to(employeeEventsExchange).with("employee.*");
    }

    @Bean
    public Binding customerSuspendedBinding(Queue coreCustomerQueue, TopicExchange customerEventsExchange) {
        return BindingBuilder.bind(coreCustomerQueue).to(customerEventsExchange).with(MessagingConstants.ROUTING_CUSTOMER_SUSPENDED);
    }

    @Bean
    public Binding customerDeactivatedBinding(Queue coreCustomerQueue, TopicExchange customerEventsExchange) {
        return BindingBuilder.bind(coreCustomerQueue).to(customerEventsExchange).with(MessagingConstants.ROUTING_CUSTOMER_DEACTIVATED);
    }

    @Bean
    public Binding authDlqBinding(Queue coreAuthDlq, DirectExchange coreDeadLetterExchange) {
        return BindingBuilder.bind(coreAuthDlq).to(coreDeadLetterExchange).with(CORE_AUTH_EVENTS_DLQ);
    }

    @Bean
    public Binding employeeDlqBinding(Queue coreEmployeeDlq, DirectExchange coreDeadLetterExchange) {
        return BindingBuilder.bind(coreEmployeeDlq).to(coreDeadLetterExchange).with(CORE_EMPLOYEE_EVENTS_DLQ);
    }

    @Bean
    public Binding customerDlqBinding(Queue coreCustomerDlq, DirectExchange coreDeadLetterExchange) {
        return BindingBuilder.bind(coreCustomerDlq).to(coreDeadLetterExchange).with(CORE_CUSTOMER_EVENTS_DLQ);
    }
}
