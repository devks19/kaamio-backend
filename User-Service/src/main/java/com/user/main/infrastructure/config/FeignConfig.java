package com.user.main.infrastructure.config;

import com.user.main.shared.constants.SecurityConstants;
import feign.RequestInterceptor;
import org.slf4j.MDC;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class FeignConfig {

    @Bean
    public RequestInterceptor internalServiceAuthInterceptor(AuthSecurityProperties authSecurityProperties) {
        return template -> {
            String secret = authSecurityProperties.getSecurity().getInternalServiceSecret();
            if (secret != null && !secret.isBlank()) {
                template.header(SecurityConstants.HEADER_INTERNAL_SECRET, secret);
            }
            String traceId = MDC.get(SecurityConstants.MDC_TRACE_ID);
            if (traceId != null && !traceId.isBlank()) {
                template.header(SecurityConstants.HEADER_TRACE_ID, traceId);
            }
        };
    }
}
