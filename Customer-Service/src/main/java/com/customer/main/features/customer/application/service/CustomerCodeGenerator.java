package com.customer.main.features.customer.application.service;

import com.customer.main.features.customer.infrastructure.persistence.repository.JpaCustomerRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class CustomerCodeGenerator {

    private final JpaCustomerRepository customerRepository;

    public String nextCode() {
        Long seq = customerRepository.nextCustomerCodeSequence();
        long value = seq != null ? seq : 1L;
        return "CUST-%05d".formatted(value);
    }
}
