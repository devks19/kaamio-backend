package com.employee.main;

import com.employee.main.features.employee.domain.enums.AccountLifecycleState;
import com.employee.main.features.employee.domain.enums.EmploymentStatus;
import com.employee.main.features.employee.domain.enums.EmploymentType;
import com.employee.main.features.employee.infrastructure.persistence.entity.EmployeeEntity;
import com.employee.main.features.employee.infrastructure.persistence.repository.JpaEmployeeRepository;
import com.employee.main.features.lifecycle.application.service.EmployeeLifecycleEventHandlerService;
import com.employee.main.features.lifecycle.infrastructure.persistence.entity.OutboxEventEntity;
import com.employee.main.features.lifecycle.infrastructure.persistence.repository.OutboxEventRepository;
import com.employee.main.shared.constants.MessagingConstants;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class Phase82CrossServiceEmployeeIntegrationTest {

    @Autowired
    private JpaEmployeeRepository employeeRepository;

    @Autowired
    private EmployeeLifecycleEventHandlerService lifecycleEventHandler;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void propagatesAuthAccountStatusChangeToEmployeeUpdatedOutboxIdempotentlyWithOrderingGuard() throws Exception {
        UUID authUserId = UUID.randomUUID();
        UUID employeeId = UUID.randomUUID();
        String suffix = employeeId.toString().substring(0, 6);

        EmployeeEntity employee = new EmployeeEntity();
        employee.setId(employeeId);
        employee.setAuthUserId(authUserId);
        employee.setEmployeeCode("EMP-P82-" + suffix);
        employee.setWorkEmail("p82-" + suffix + "@kaamio.test");
        employee.setFullName("Phase82 Employee");
        employee.setEmploymentType(EmploymentType.FULL_TIME);
        employee.setEmploymentStatus(EmploymentStatus.ACTIVE);
        employee.setAccountStatus(AccountLifecycleState.ACTIVE);
        employee.setJoiningDate(LocalDate.of(2026, 12, 1));
        employeeRepository.saveAndFlush(employee);

        Instant t1 = Instant.now().plusSeconds(30);
        String suspendEvtId = "auth-susp-" + UUID.randomUUID();
        boolean first = lifecycleEventHandler.processEvent(
                suspendEvtId,
                MessagingConstants.EVENT_ACCOUNT_STATUS_CHANGED,
                1,
                "trace-auth-susp-1",
                t1,
                """
                        {"userId":"%s","previousStatus":"ACTIVE","newStatus":"SUSPENDED","reason":"FRAUD_REVIEW"}
                        """.formatted(authUserId)
        );
        assertThat(first).isTrue();
        assertThat(employeeRepository.findById(employeeId).orElseThrow().getAccountStatus())
                .isEqualTo(AccountLifecycleState.SUSPENDED);

        // Duplicate delivery must be ignored by inbox and not emit duplicate outbox events
        boolean duplicate = lifecycleEventHandler.processEvent(
                suspendEvtId,
                MessagingConstants.EVENT_ACCOUNT_STATUS_CHANGED,
                1,
                "trace-auth-susp-1",
                t1,
                """
                        {"userId":"%s","previousStatus":"ACTIVE","newStatus":"SUSPENDED","reason":"FRAUD_REVIEW"}
                        """.formatted(authUserId)
        );
        assertThat(duplicate).isFalse();

        // Out-of-order stale reactivation arriving with older timestamp must not override SUSPENDED state
        boolean staleApplied = lifecycleEventHandler.processEvent(
                "auth-stale-" + UUID.randomUUID(),
                MessagingConstants.EVENT_ACCOUNT_STATUS_CHANGED,
                1,
                "trace-auth-stale",
                t1.minusSeconds(120),
                """
                        {"userId":"%s","previousStatus":"PENDING_VERIFICATION","newStatus":"ACTIVE","reason":"OLD_ACTIVATION"}
                        """.formatted(authUserId)
        );
        assertThat(staleApplied).isTrue();
        assertThat(employeeRepository.findById(employeeId).orElseThrow().getAccountStatus())
                .isEqualTo(AccountLifecycleState.SUSPENDED);

        List<OutboxEventEntity> emittedForEmployee = outboxEventRepository.findAll().stream()
                .filter(e -> employeeId.equals(e.getAggregateId())
                        && MessagingConstants.EVENT_EMPLOYEE_UPDATED.equals(e.getEventType()))
                .toList();
        assertThat(emittedForEmployee).hasSize(1);

        JsonNode payload = objectMapper.readTree(emittedForEmployee.getFirst().getPayload());
        assertThat(emittedForEmployee.getFirst().getRoutingKey()).isEqualTo(MessagingConstants.ROUTING_EMPLOYEE_UPDATED);
        assertThat(emittedForEmployee.getFirst().getCorrelationId()).isEqualTo("trace-auth-susp-1");
        assertThat(payload.get("employeeId").asString()).isEqualTo(employeeId.toString());
        assertThat(payload.get("authUserId").asString()).isEqualTo(authUserId.toString());
        assertThat(payload.get("employmentStatus").asString()).isEqualTo("ACTIVE");
        assertThat(payload.get("accountStatus").asString()).isEqualTo("SUSPENDED");
    }
}
