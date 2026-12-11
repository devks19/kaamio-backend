package com.customer.main.features.customer.infrastructure.client;

import com.customer.main.features.customer.application.port.out.AuthAccountPort;
import com.customer.main.features.customer.application.port.out.UserProfilePort;
import com.customer.main.infrastructure.config.CustomerProperties;
import com.customer.main.infrastructure.security.AuthzSnapshotService;
import com.customer.main.shared.exception.ErrorCode;
import com.customer.main.shared.exception.ExternalServiceException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ExternalCustomerDirectoryAdapterTest {

    private AuthServiceFeignClient authClient;
    private UserServiceFeignClient userClient;
    private ExternalCustomerDirectoryAdapter adapter;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        authClient = mock(AuthServiceFeignClient.class);
        userClient = mock(UserServiceFeignClient.class);

        ObjectProvider<AuthServiceFeignClient> authProvider = mock(ObjectProvider.class);
        ObjectProvider<UserServiceFeignClient> userProvider = mock(ObjectProvider.class);
        when(authProvider.getIfAvailable()).thenReturn(authClient);
        when(userProvider.getIfAvailable()).thenReturn(userClient);

        CustomerProperties props = new CustomerProperties();
        props.getClients().setEnabled(true);
        props.getClients().setFailureBackoff(Duration.ofSeconds(15));

        adapter = new ExternalCustomerDirectoryAdapter(
                authProvider,
                userProvider,
                props,
                Clock.fixed(Instant.parse("2026-12-09T10:00:00Z"), ZoneOffset.UTC)
        );
    }

    @Test
    void parsesAuthAndUserResponsesCleanly() {
        UUID userId = UUID.randomUUID();
        when(authClient.evaluatePermissions(any())).thenReturn(objectMapper.readTree("""
                {"isError":false,"data":{"active":true,"roles":["ROLE_SUPPORT"],"effectivePermissions":["customer:read","customer:write"]}}
                """));
        when(authClient.getAccount(userId)).thenReturn(objectMapper.readTree("""
                {"isError":false,"data":{"userId":"%s","email":"cust@kaamio.test","status":"ACTIVE","emailVerified":true}}
                """.formatted(userId)));
        when(userClient.getUserProfile(userId)).thenReturn(objectMapper.readTree("""
                {"isError":false,"data":{"userId":"%s","email":"cust@kaamio.test","firstName":"Neha","lastName":"Patel","profileStatus":"ACTIVE"}}
                """.formatted(userId)));

        AuthzSnapshotService.AuthzSnapshot authz = adapter.fetchAuthorities(userId);
        AuthAccountPort.AuthAccountSnapshot account = adapter.findAccount(userId);
        UserProfilePort.UserProfileSnapshot profile = adapter.findProfile(userId);

        assertThat(authz.active()).isTrue();
        assertThat(authz.permissions()).containsExactlyInAnyOrder("customer:read", "customer:write");
        assertThat(account.status()).isEqualTo("ACTIVE");
        assertThat(profile.fullName()).isEqualTo("Neha Patel");
    }

    @Test
    void opensBackoffWhenAuthServiceFails() {
        UUID userId = UUID.randomUUID();
        when(authClient.getAccount(userId)).thenThrow(new RuntimeException("timeout"));

        assertThatThrownBy(() -> adapter.findAccount(userId))
                .isInstanceOf(ExternalServiceException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.EXTERNAL_SERVICE_UNAVAILABLE);

        assertThatThrownBy(() -> adapter.findAccount(userId))
                .isInstanceOf(ExternalServiceException.class);
    }
}
