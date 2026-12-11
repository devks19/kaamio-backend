package com.notification.main.infrastructure.config;

import com.notification.main.shared.constants.MessagingConstants;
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
@ConditionalOnProperty(name = "app.notification.messaging.enabled", havingValue = "true")
public class RabbitMqConfig {

    public static final String AUTH_QUEUE = "kaamio.notification.auth.queue";
    public static final String USER_QUEUE = "kaamio.notification.user.queue";
    public static final String EMPLOYEE_QUEUE = "kaamio.notification.employee.queue";
    public static final String CUSTOMER_QUEUE = "kaamio.notification.customer.queue";
    public static final String CORE_QUEUE = "kaamio.notification.core.queue";

    public static final String AUTH_DLQ = "kaamio.notification.auth.dlq";
    public static final String USER_DLQ = "kaamio.notification.user.dlq";
    public static final String EMPLOYEE_DLQ = "kaamio.notification.employee.dlq";
    public static final String CUSTOMER_DLQ = "kaamio.notification.customer.dlq";
    public static final String CORE_DLQ = "kaamio.notification.core.dlq";

    @Bean
    public TopicExchange authEventsExchange(NotificationProperties props) {
        return new TopicExchange(props.getMessaging().getAuthExchange(), true, false);
    }

    @Bean
    public TopicExchange userEventsExchange(NotificationProperties props) {
        return new TopicExchange(props.getMessaging().getUserExchange(), true, false);
    }

    @Bean
    public TopicExchange employeeEventsExchange(NotificationProperties props) {
        return new TopicExchange(props.getMessaging().getEmployeeExchange(), true, false);
    }

    @Bean
    public TopicExchange customerEventsExchange(NotificationProperties props) {
        return new TopicExchange(props.getMessaging().getCustomerExchange(), true, false);
    }

    @Bean
    public TopicExchange coreEventsExchange(NotificationProperties props) {
        return new TopicExchange(props.getMessaging().getCoreExchange(), true, false);
    }

    @Bean
    public DirectExchange notificationDeadLetterExchange(NotificationProperties props) {
        return new DirectExchange(props.getMessaging().getDlxExchange(), true, false);
    }

    @Bean
    public Queue authQueue(NotificationProperties props) {
        return durableWithDlq(AUTH_QUEUE, props.getMessaging().getDlxExchange(), AUTH_DLQ);
    }

    @Bean
    public Queue userQueue(NotificationProperties props) {
        return durableWithDlq(USER_QUEUE, props.getMessaging().getDlxExchange(), USER_DLQ);
    }

    @Bean
    public Queue employeeQueue(NotificationProperties props) {
        return durableWithDlq(EMPLOYEE_QUEUE, props.getMessaging().getDlxExchange(), EMPLOYEE_DLQ);
    }

    @Bean
    public Queue customerQueue(NotificationProperties props) {
        return durableWithDlq(CUSTOMER_QUEUE, props.getMessaging().getDlxExchange(), CUSTOMER_DLQ);
    }

    @Bean
    public Queue coreQueue(NotificationProperties props) {
        return durableWithDlq(CORE_QUEUE, props.getMessaging().getDlxExchange(), CORE_DLQ);
    }

    @Bean public Queue authDlq() { return QueueBuilder.durable(AUTH_DLQ).build(); }
    @Bean public Queue userDlq() { return QueueBuilder.durable(USER_DLQ).build(); }
    @Bean public Queue employeeDlq() { return QueueBuilder.durable(EMPLOYEE_DLQ).build(); }
    @Bean public Queue customerDlq() { return QueueBuilder.durable(CUSTOMER_DLQ).build(); }
    @Bean public Queue coreDlq() { return QueueBuilder.durable(CORE_DLQ).build(); }

    // Bindings for Auth Exchange
    @Bean public Binding authRegBinding(Queue authQueue, TopicExchange authEventsExchange) {
        return BindingBuilder.bind(authQueue).to(authEventsExchange).with(MessagingConstants.ROUTING_AUTH_ACCOUNT_REGISTERED);
    }
    @Bean public Binding authVerifyBinding(Queue authQueue, TopicExchange authEventsExchange) {
        return BindingBuilder.bind(authQueue).to(authEventsExchange).with(MessagingConstants.ROUTING_AUTH_EMAIL_VERIFICATION);
    }
    @Bean public Binding authResetBinding(Queue authQueue, TopicExchange authEventsExchange) {
        return BindingBuilder.bind(authQueue).to(authEventsExchange).with(MessagingConstants.ROUTING_AUTH_PASSWORD_RESET);
    }
    @Bean public Binding authStatusBinding(Queue authQueue, TopicExchange authEventsExchange) {
        return BindingBuilder.bind(authQueue).to(authEventsExchange).with(MessagingConstants.ROUTING_AUTH_ACCOUNT_STATUS_CHANGED);
    }
    @Bean public Binding authPermsBinding(Queue authQueue, TopicExchange authEventsExchange) {
        return BindingBuilder.bind(authQueue).to(authEventsExchange).with(MessagingConstants.ROUTING_AUTH_PERMISSIONS_INVALIDATED);
    }

    // Bindings for User, Employee, Customer, Core Exchanges
    @Bean public Binding userEventsBinding(Queue userQueue, TopicExchange userEventsExchange) {
        return BindingBuilder.bind(userQueue).to(userEventsExchange).with("user.profile.*");
    }
    @Bean public Binding employeeEventsBinding(Queue employeeQueue, TopicExchange employeeEventsExchange) {
        return BindingBuilder.bind(employeeQueue).to(employeeEventsExchange).with("employee.*");
    }
    @Bean public Binding customerEventsBinding(Queue customerQueue, TopicExchange customerEventsExchange) {
        return BindingBuilder.bind(customerQueue).to(customerEventsExchange).with("customer.*");
    }
    @Bean public Binding coreEventsBinding(Queue coreQueue, TopicExchange coreEventsExchange) {
        return BindingBuilder.bind(coreQueue).to(coreEventsExchange).with("core.*");
    }

    // DLQ Bindings
    @Bean public Binding authDlqBinding(Queue authDlq, DirectExchange notificationDeadLetterExchange) {
        return BindingBuilder.bind(authDlq).to(notificationDeadLetterExchange).with(AUTH_DLQ);
    }
    @Bean public Binding userDlqBinding(Queue userDlq, DirectExchange notificationDeadLetterExchange) {
        return BindingBuilder.bind(userDlq).to(notificationDeadLetterExchange).with(USER_DLQ);
    }
    @Bean public Binding employeeDlqBinding(Queue employeeDlq, DirectExchange notificationDeadLetterExchange) {
        return BindingBuilder.bind(employeeDlq).to(notificationDeadLetterExchange).with(EMPLOYEE_DLQ);
    }
    @Bean public Binding customerDlqBinding(Queue customerDlq, DirectExchange notificationDeadLetterExchange) {
        return BindingBuilder.bind(customerDlq).to(notificationDeadLetterExchange).with(CUSTOMER_DLQ);
    }
    @Bean public Binding coreDlqBinding(Queue coreDlq, DirectExchange notificationDeadLetterExchange) {
        return BindingBuilder.bind(coreDlq).to(notificationDeadLetterExchange).with(CORE_DLQ);
    }

    private Queue durableWithDlq(String queueName, String dlxExchange, String dlqRoutingKey) {
        return QueueBuilder.durable(queueName)
                .deadLetterExchange(dlxExchange)
                .deadLetterRoutingKey(dlqRoutingKey)
                .build();
    }
}
