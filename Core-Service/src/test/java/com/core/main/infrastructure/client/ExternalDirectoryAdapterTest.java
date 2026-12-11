package com.core.main.infrastructure.client;

import com.core.main.infrastructure.config.CoreProperties;
import com.core.main.shared.exception.ErrorCode;
import com.core.main.shared.exception.ExternalServiceException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ExternalDirectoryAdapterTest {

    @SuppressWarnings("unchecked")
    @Test
    void verifiesCustomerAndRetriesTransientFailuresWithCircuitBreaker() {
        AuthServiceFeignClient authClient = mock(AuthServiceFeignClient.class);
        CustomerServiceFeignClient customerClient = mock(CustomerServiceFeignClient.class);
        EmployeeServiceFeignClient employeeClient = mock(EmployeeServiceFeignClient.class);

        ObjectProvider<AuthServiceFeignClient> authProv = mock(ObjectProvider.class);
        ObjectProvider<CustomerServiceFeignClient> custProv = mock(ObjectProvider.class);
        ObjectProvider<EmployeeServiceFeignClient> empProv = mock(ObjectProvider.class);
        when(authProv.getIfAvailable()).thenReturn(authClient);
        when(custProv.getIfAvailable()).thenReturn(customerClient);
        when(empProv.getIfAvailable()).thenReturn(employeeClient);

        CoreProperties props = new CoreProperties();
        props.getClients().setEnabled(true);
        props.getClients().setFailureBackoff(Duration.ofSeconds(15));

        ExternalDirectoryAdapter adapter = new ExternalDirectoryAdapter(authProv, custProv, empProv, props);

        UUID custId = UUID.randomUUID();
        UUID addrId = UUID.randomUUID();
        ObjectMapper om = new ObjectMapper();

        when(customerClient.getCustomerSummary(custId)).thenReturn(om.readTree("""
                {"isError":false,"data":{"customerId":"%s","status":"ACTIVE"}}
                """.formatted(custId)));
        when(customerClient.getCustomerAddress(custId, addrId)).thenReturn(om.readTree("""
                {"isError":false,"data":{"active":true,"latitude":12.9716,"longitude":77.5946}}
                """));

        ExternalDirectoryPort.CustomerSnapshot snap = adapter.verifyCustomerAndAddress(custId, addrId);
        assertThat(snap.status()).isEqualTo("ACTIVE");
        assertThat(snap.addressLatitude()).isEqualTo(12.9716);

        UUID empId = UUID.randomUUID();
        when(employeeClient.getEmployeeSummary(empId)).thenThrow(new RuntimeException("transient io failure"));

        assertThatThrownBy(() -> adapter.verifyEmployeeProvider(empId))
                .isInstanceOf(ExternalServiceException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.EXTERNAL_SERVICE_UNAVAILABLE);
        verify(employeeClient, times(2)).getEmployeeSummary(empId);
    }
}
