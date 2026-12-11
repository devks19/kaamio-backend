package com.user.main.features.profile.infrastructure.client;

import com.user.main.features.profile.application.port.out.AuthAccountClientPort;
import com.user.main.infrastructure.config.UserProperties;
import com.user.main.infrastructure.security.AuthzSnapshotService;
import feign.FeignException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Slf4j
@Component
public class AuthServiceClientAdapter implements AuthzSnapshotService.AuthPermissionLookup, AuthAccountClientPort {

    private final AuthServiceFeignClient feignClient;
    private final UserProperties userProperties;
    private final Clock clock;
    private volatile long suspendedUntilMillis;

    public AuthServiceClientAdapter(
            AuthServiceFeignClient feignClient,
            UserProperties userProperties,
            Clock clock
    ) {
        this.feignClient = feignClient;
        this.userProperties = userProperties;
        this.clock = clock;
    }

    @Override
    public AuthzSnapshotService.AuthzSnapshot fetchAuthorities(UUID userId) {
        if (!isClientActive()) {
            return null;
        }
        try {
            AuthServiceFeignClient.AuthApiEnvelope<AuthServiceFeignClient.PermissionEvaluationPayload> response =
                    feignClient.evaluatePermissions(
                            new AuthServiceFeignClient.EvaluatePermissionsPayload(userId, Set.of(), Set.of(), false)
                    );
            if (response == null || response.isError() || response.data() == null) {
                return null;
            }
            AuthServiceFeignClient.PermissionEvaluationPayload data = response.data();
            return new AuthzSnapshotService.AuthzSnapshot(
                    data.active(),
                    data.roles() != null ? Set.copyOf(data.roles()) : Set.of(),
                    data.effectivePermissions() != null ? Set.copyOf(data.effectivePermissions()) : Set.of()
            );
        } catch (FeignException.NotFound ex) {
            return new AuthzSnapshotService.AuthzSnapshot(false, Set.of(), Set.of());
        } catch (Exception ex) {
            recordFailure("evaluatePermissions", ex);
            return null;
        }
    }

    @Override
    public Optional<AuthAccountStatusSnapshot> fetchAccountStatus(UUID authUserId) {
        if (!isClientActive()) {
            return Optional.empty();
        }
        try {
            AuthServiceFeignClient.AuthApiEnvelope<AuthServiceFeignClient.AuthAccountPayload> response =
                    feignClient.getAccountStatus(authUserId);
            if (response == null || response.isError() || response.data() == null) {
                return Optional.empty();
            }
            AuthServiceFeignClient.AuthAccountPayload data = response.data();
            return Optional.of(new AuthAccountStatusSnapshot(
                    data.userId(),
                    data.email(),
                    data.status(),
                    data.emailVerified()
            ));
        } catch (FeignException.NotFound ex) {
            return Optional.empty();
        } catch (Exception ex) {
            recordFailure("getAccountStatus", ex);
            return Optional.empty();
        }
    }

    private boolean isClientActive() {
        return userProperties.getAuthClient().isEnabled()
                && clock.instant().toEpochMilli() >= suspendedUntilMillis;
    }

    private void recordFailure(String operation, Exception ex) {
        long backoffMs = userProperties.getAuthClient().getFailureBackoff().toMillis();
        long until = clock.instant().toEpochMilli() + backoffMs;
        boolean newlyTripped = until > suspendedUntilMillis;
        suspendedUntilMillis = until;
        if (newlyTripped) {
            log.warn("Auth-Service unavailable during {}; falling back for {} ms: {}",
                    operation, backoffMs, ex.getMessage());
        }
    }
}
