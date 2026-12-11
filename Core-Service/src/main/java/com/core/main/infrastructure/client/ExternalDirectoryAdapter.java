package com.core.main.infrastructure.client;

import com.core.main.infrastructure.config.CoreProperties;
import com.core.main.infrastructure.security.AuthzSnapshotService;
import com.core.main.shared.exception.ConflictException;
import com.core.main.shared.exception.ErrorCode;
import com.core.main.shared.exception.ExternalServiceException;
import com.core.main.shared.exception.ValidationException;
import feign.FeignException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.time.Duration;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

@Slf4j
@Component
public class ExternalDirectoryAdapter
        implements ExternalDirectoryPort, AuthzSnapshotService.AuthPermissionLookup {

    private final ObjectProvider<AuthServiceFeignClient> authClientProvider;
    private final ObjectProvider<CustomerServiceFeignClient> customerClientProvider;
    private final ObjectProvider<EmployeeServiceFeignClient> employeeClientProvider;
    private final CoreProperties coreProperties;
    private final CircuitBreaker authCircuitBreaker;
    private final CircuitBreaker customerCircuitBreaker;
    private final CircuitBreaker employeeCircuitBreaker;
    private final Retry retry;

    public ExternalDirectoryAdapter(
            ObjectProvider<AuthServiceFeignClient> authClientProvider,
            ObjectProvider<CustomerServiceFeignClient> customerClientProvider,
            ObjectProvider<EmployeeServiceFeignClient> employeeClientProvider,
            CoreProperties coreProperties
    ) {
        this.authClientProvider = authClientProvider;
        this.customerClientProvider = customerClientProvider;
        this.employeeClientProvider = employeeClientProvider;
        this.coreProperties = coreProperties;

        Duration waitDuration = coreProperties.getClients().getFailureBackoff();
        CircuitBreakerConfig cbConfig = CircuitBreakerConfig.custom()
                .failureRateThreshold(50)
                .slidingWindowSize(10)
                .minimumNumberOfCalls(3)
                .waitDurationInOpenState(waitDuration)
                .ignoreExceptions(FeignException.FeignClientException.class, ValidationException.class, ConflictException.class)
                .build();

        this.authCircuitBreaker = CircuitBreaker.of("auth-service", cbConfig);
        this.customerCircuitBreaker = CircuitBreaker.of("customer-service", cbConfig);
        this.employeeCircuitBreaker = CircuitBreaker.of("employee-service", cbConfig);

        this.retry = Retry.of("external-directory-retry", RetryConfig.custom()
                .maxAttempts(2)
                .waitDuration(Duration.ofMillis(100))
                .retryOnException(ex -> !(ex instanceof FeignException.FeignClientException)
                        && !(ex instanceof ValidationException)
                        && !(ex instanceof ConflictException))
                .build());
    }

    @Override
    public AuthzSnapshotService.AuthzSnapshot fetchAuthorities(UUID userId) {
        if (!coreProperties.getClients().isEnabled()) {
            return null;
        }
        AuthServiceFeignClient client = authClientProvider.getIfAvailable();
        if (client == null) {
            return null;
        }
        try {
            JsonNode response = executeProtected(authCircuitBreaker, () -> client.evaluatePermissions(
                    new AuthServiceFeignClient.PermissionEvaluateRequest(userId, Set.of(), Set.of(), false)
            ));
            JsonNode data = unwrapData(response);
            if (data == null || data.isNull()) {
                return null;
            }
            boolean active = !data.has("active") || data.get("active").asBoolean(true);
            return new AuthzSnapshotService.AuthzSnapshot(
                    active,
                    readStringSet(data.get("roles")),
                    readStringSet(data.get("effectivePermissions"))
            );
        } catch (Exception ex) {
            log.warn("Auth-Service permission lookup degraded for userId={}: {}", userId, ex.getMessage());
            return null;
        }
    }

    @Override
    public CustomerSnapshot verifyCustomerAndAddress(UUID customerId, UUID addressId) {
        if (!coreProperties.getClients().isEnabled()) {
            return null;
        }
        CustomerServiceFeignClient client = customerClientProvider.getIfAvailable();
        if (client == null) {
            return null;
        }
        try {
            JsonNode custRes = executeProtected(customerCircuitBreaker, () -> client.getCustomerSummary(customerId));
            JsonNode custData = unwrapData(custRes);
            if (custData == null || custData.isNull()) {
                throw new ValidationException("Referenced customerId does not exist in Customer Service");
            }
            String status = readText(custData, "status");
            if (!"ACTIVE".equalsIgnoreCase(status)) {
                throw new ConflictException(
                        ErrorCode.BOOKING_UNAVAILABLE,
                        "Customer status '" + status + "' is not eligible for booking"
                );
            }
            String authUserText = readText(custData, "authUserId");
            UUID authUserId = (authUserText != null && !authUserText.isBlank()) ? UUID.fromString(authUserText) : null;

            Double lat = null;
            Double lon = null;
            if (addressId != null) {
                JsonNode addrRes = executeProtected(customerCircuitBreaker, () -> client.getCustomerAddress(customerId, addressId));
                JsonNode addrData = unwrapData(addrRes);
                if (addrData == null || addrData.isNull()) {
                    throw new ValidationException("Referenced addressId does not belong to customer");
                }
                if (addrData.has("active") && !addrData.get("active").asBoolean(true)) {
                    throw new ValidationException("Selected customer address is inactive");
                }
                if (addrData.has("latitude") && !addrData.get("latitude").isNull()) {
                    lat = addrData.get("latitude").asDouble();
                }
                if (addrData.has("longitude") && !addrData.get("longitude").isNull()) {
                    lon = addrData.get("longitude").asDouble();
                }
            }
            return new CustomerSnapshot(customerId, authUserId, status, lat, lon);
        } catch (FeignException.NotFound ex) {
            throw new ValidationException("Referenced customerId or addressId was not found in Customer Service");
        } catch (ValidationException | ConflictException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ExternalServiceException(
                    ErrorCode.EXTERNAL_SERVICE_UNAVAILABLE,
                    "Unable to verify customer details with Customer Service",
                    ex
            );
        }
    }

    @Override
    public ProviderEmployeeSnapshot verifyEmployeeProvider(UUID employeeId) {
        if (!coreProperties.getClients().isEnabled()) {
            return null;
        }
        EmployeeServiceFeignClient client = employeeClientProvider.getIfAvailable();
        if (client == null) {
            return null;
        }
        try {
            JsonNode empRes = executeProtected(employeeCircuitBreaker, () -> client.getEmployeeSummary(employeeId));
            JsonNode empData = unwrapData(empRes);
            if (empData == null || empData.isNull()) {
                throw new ValidationException("Referenced employee provider does not exist in Employee Service");
            }
            return new ProviderEmployeeSnapshot(
                    employeeId,
                    readText(empData, "employeeCode"),
                    readText(empData, "fullName"),
                    readText(empData, "employmentStatus"),
                    readText(empData, "accountStatus")
            );
        } catch (FeignException.NotFound ex) {
            throw new ValidationException("Referenced employee provider was not found in Employee Service");
        } catch (ValidationException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ExternalServiceException(
                    ErrorCode.EXTERNAL_SERVICE_UNAVAILABLE,
                    "Unable to verify employee eligibility with Employee Service",
                    ex
            );
        }
    }

    private <T> T executeProtected(CircuitBreaker cb, Supplier<T> supplier) {
        Supplier<T> cbProtected = CircuitBreaker.decorateSupplier(cb, supplier);
        return Retry.decorateSupplier(retry, cbProtected).get();
    }

    private JsonNode unwrapData(JsonNode response) {
        if (response == null || response.isNull()) {
            return null;
        }
        return response.has("data") ? response.get("data") : response;
    }

    private String readText(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return (value == null || value.isNull()) ? null : value.asString();
    }

    private Set<String> readStringSet(JsonNode arrayNode) {
        if (arrayNode == null || !arrayNode.isArray()) {
            return Set.of();
        }
        Set<String> result = new HashSet<>();
        for (JsonNode element : arrayNode) {
            if (!element.isNull()) {
                result.add(element.asString());
            }
        }
        return Set.copyOf(result);
    }
}
