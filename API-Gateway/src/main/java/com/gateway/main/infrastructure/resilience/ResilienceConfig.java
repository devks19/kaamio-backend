package com.gateway.main.infrastructure.resilience;

import com.gateway.main.infrastructure.config.GatewayProperties;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.timelimiter.TimeLimiterConfig;
import io.netty.channel.ChannelOption;
import io.netty.handler.timeout.ReadTimeoutHandler;
import io.netty.handler.timeout.WriteTimeoutHandler;
import org.springframework.cloud.circuitbreaker.resilience4j.ReactiveResilience4JCircuitBreakerFactory;
import org.springframework.cloud.circuitbreaker.resilience4j.Resilience4JConfigBuilder;
import org.springframework.cloud.client.circuitbreaker.Customizer;
import org.springframework.cloud.gateway.config.HttpClientCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.TimeUnit;

@Configuration
public class ResilienceConfig {

    public static final String CB_AUTH = "cb-auth-service";
    public static final String CB_USER = "cb-user-service";
    public static final String CB_EMPLOYEE = "cb-employee-service";
    public static final String CB_EMPLOYEE_DOCUMENTS = "cb-employee-documents";
    public static final String CB_CUSTOMER = "cb-customer-service";
    public static final String CB_CORE = "cb-core-service";
    public static final String CB_NOTIFICATION = "cb-notification-service";

    @Bean
    public Customizer<ReactiveResilience4JCircuitBreakerFactory> defaultCircuitBreakerCustomizer(GatewayProperties properties) {
        GatewayProperties.ResilienceProperties r = properties.getResilience();

        CircuitBreakerConfig cbConfig = CircuitBreakerConfig.custom()
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(r.getSlidingWindowSize())
                .minimumNumberOfCalls(r.getMinimumNumberOfCalls())
                .failureRateThreshold(r.getFailureRateThreshold())
                .slowCallRateThreshold(r.getSlowCallRateThreshold())
                .slowCallDurationThreshold(r.getSlowCallDurationThreshold())
                .waitDurationInOpenState(r.getWaitDurationInOpenState())
                .permittedNumberOfCallsInHalfOpenState(r.getPermittedNumberOfCallsInHalfOpenState())
                .automaticTransitionFromOpenToHalfOpenEnabled(true)
                .build();

        TimeLimiterConfig standardTl = TimeLimiterConfig.custom()
                .timeoutDuration(r.getTimeoutDuration())
                .cancelRunningFuture(true)
                .build();

        TimeLimiterConfig uploadTl = TimeLimiterConfig.custom()
                .timeoutDuration(properties.getTimeouts().getUploadResponseTimeout())
                .cancelRunningFuture(true)
                .build();

        return factory -> {
            factory.configureDefault(id -> new Resilience4JConfigBuilder(id)
                    .circuitBreakerConfig(cbConfig)
                    .timeLimiterConfig(standardTl)
                    .build());

            factory.configure(builder -> builder
                    .circuitBreakerConfig(cbConfig)
                    .timeLimiterConfig(uploadTl), CB_EMPLOYEE_DOCUMENTS);
        };
    }

    @Bean
    public HttpClientCustomizer gatewayHttpClientCustomizer(GatewayProperties properties) {
        GatewayProperties.TimeoutProperties timeouts = properties.getTimeouts();
        long responseTimeoutMs = timeouts.getResponseTimeout().toMillis();
        return httpClient -> httpClient
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, timeouts.getConnectTimeoutMs())
                .responseTimeout(timeouts.getResponseTimeout())
                .doOnConnected(conn -> conn
                        .addHandlerLast(new ReadTimeoutHandler(Math.max(responseTimeoutMs, 1000L), TimeUnit.MILLISECONDS))
                        .addHandlerLast(new WriteTimeoutHandler(Math.max(responseTimeoutMs, 1000L), TimeUnit.MILLISECONDS)));
    }
}
