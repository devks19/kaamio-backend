package com.notification.main.infrastructure.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Getter
@Setter
@ConfigurationProperties(prefix = "app.auth")
public class AuthSecurityProperties {

    private Jwt jwt = new Jwt();
    private Security security = new Security();

    @Getter
    @Setter
    public static class Jwt {
        private String issuer = "kaamio-auth-service";
        private String secret;
    }

    @Getter
    @Setter
    public static class Security {
        private String internalServiceSecret;
    }
}
