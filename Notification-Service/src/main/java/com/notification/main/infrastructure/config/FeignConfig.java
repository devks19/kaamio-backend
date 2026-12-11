package com.notification.main.infrastructure.config;

import com.notification.main.shared.constants.SecurityConstants;
import feign.RequestInterceptor;
import org.slf4j.MDC;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class FeignConfig {

    @Bean
    public RequestInterceptor internalServiceAuthInterceptor(AuthSecurityProperties authSecurityProperties) {
        return template -> {
            String internalSecret = authSecurityProperties.getSecurity().getInternalServiceSecret();
            if (internalSecret != null && !internalSecret.isBlank()) {
                template.header(SecurityConstants.HEADER_INTERNAL_SECRET, internalSecret);
            }
            String traceId = MDC.get(SecurityConstants.MDC_TRACE_ID);
            if (traceId != null && !traceId.isBlank()) {
                template.header(SecurityConstants.HEADER_TRACE_ID, traceId);
            }
        };
    }
}
