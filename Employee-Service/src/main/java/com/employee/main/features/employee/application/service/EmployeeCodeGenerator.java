package com.employee.main.features.employee.application.service;

import com.employee.main.features.employee.infrastructure.persistence.repository.JpaEmployeeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class EmployeeCodeGenerator {

    private final JpaEmployeeRepository employeeRepository;

    public String nextCode() {
        Long seq = employeeRepository.nextEmployeeCodeSequence();
        long value = seq != null ? seq : 1L;
        return "EMP-%04d".formatted(value);
    }
}
