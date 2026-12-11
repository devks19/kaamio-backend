package com.employee.main.features.employee.infrastructure.persistence.repository;

import com.employee.main.features.employee.api.dto.response.EmployeeSummaryResponse;
import com.employee.main.features.employee.domain.enums.EmploymentStatus;
import com.employee.main.features.employee.domain.enums.EmploymentType;
import com.employee.main.features.employee.infrastructure.persistence.entity.EmployeeEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface JpaEmployeeRepository extends JpaRepository<EmployeeEntity, UUID> {

    boolean existsByAuthUserId(UUID authUserId);

    boolean existsByWorkEmailIgnoreCase(String workEmail);

    boolean existsByWorkEmailIgnoreCaseAndIdNot(String workEmail, UUID id);

    boolean existsByDepartmentId(UUID departmentId);

    boolean existsByDesignationId(UUID designationId);

    boolean existsByIdAndAuthUserId(UUID employeeId, UUID authUserId);

    @Query("""
            SELECT e FROM EmployeeEntity e
            LEFT JOIN FETCH e.department
            LEFT JOIN FETCH e.designation
            WHERE e.id = :employeeId
            """)
    Optional<EmployeeEntity> findByIdWithOrg(@Param("employeeId") UUID employeeId);

    @Query("""
            SELECT e FROM EmployeeEntity e
            LEFT JOIN FETCH e.department
            LEFT JOIN FETCH e.designation
            WHERE UPPER(e.employeeCode) = UPPER(:employeeCode)
            """)
    Optional<EmployeeEntity> findByEmployeeCodeWithOrg(@Param("employeeCode") String employeeCode);

    @Query("""
            SELECT e FROM EmployeeEntity e
            LEFT JOIN FETCH e.department
            LEFT JOIN FETCH e.designation
            WHERE e.authUserId = :authUserId
            """)
    Optional<EmployeeEntity> findByAuthUserIdWithOrg(@Param("authUserId") UUID authUserId);

    Optional<EmployeeEntity> findByAuthUserId(UUID authUserId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT e FROM EmployeeEntity e WHERE e.id = :employeeId")
    Optional<EmployeeEntity> findByIdForUpdate(@Param("employeeId") UUID employeeId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT e FROM EmployeeEntity e WHERE e.id IN :ids ORDER BY e.id ASC")
    List<EmployeeEntity> findAllByIdInLockedOrderById(@Param("ids") Collection<UUID> ids);

    @Query(value = "SELECT nextval('employee_code_seq')", nativeQuery = true)
    Long nextEmployeeCodeSequence();

    @Query(
            value = """
                    SELECT new com.employee.main.features.employee.api.dto.response.EmployeeSummaryResponse(
                        e.id, e.authUserId, e.employeeCode, e.workEmail, e.fullName, e.jobTitle,
                        d.id, d.name, g.id, g.title, e.managerId,
                        e.employmentType, e.employmentStatus, e.accountStatus, e.joiningDate
                    )
                    FROM EmployeeEntity e
                    LEFT JOIN e.department d
                    LEFT JOIN e.designation g
                    WHERE (:hasStatus = false OR e.employmentStatus = :status)
                      AND (:hasDepartment = false OR d.id = :departmentId)
                      AND (:hasDesignation = false OR g.id = :designationId)
                      AND (:hasType = false OR e.employmentType = :employmentType)
                      AND (:hasSearch = false
                           OR LOWER(e.fullName) LIKE :searchPattern
                           OR LOWER(e.employeeCode) LIKE :searchPattern
                           OR LOWER(e.workEmail) LIKE :searchPattern)
                    """,
            countQuery = """
                    SELECT COUNT(e.id)
                    FROM EmployeeEntity e
                    LEFT JOIN e.department d
                    LEFT JOIN e.designation g
                    WHERE (:hasStatus = false OR e.employmentStatus = :status)
                      AND (:hasDepartment = false OR d.id = :departmentId)
                      AND (:hasDesignation = false OR g.id = :designationId)
                      AND (:hasType = false OR e.employmentType = :employmentType)
                      AND (:hasSearch = false
                           OR LOWER(e.fullName) LIKE :searchPattern
                           OR LOWER(e.employeeCode) LIKE :searchPattern
                           OR LOWER(e.workEmail) LIKE :searchPattern)
                    """
    )
    Page<EmployeeSummaryResponse> searchEmployeeSummaries(
            @Param("hasStatus") boolean hasStatus,
            @Param("status") EmploymentStatus status,
            @Param("hasDepartment") boolean hasDepartment,
            @Param("departmentId") UUID departmentId,
            @Param("hasDesignation") boolean hasDesignation,
            @Param("designationId") UUID designationId,
            @Param("hasType") boolean hasType,
            @Param("employmentType") EmploymentType employmentType,
            @Param("hasSearch") boolean hasSearch,
            @Param("searchPattern") String searchPattern,
            Pageable pageable
    );

    @Query(value = """
            WITH RECURSIVE ancestor_chain (id, manager_id, employee_code, full_name, job_title, employment_status, depth) AS (
                SELECT e.id, e.manager_id, e.employee_code, e.full_name, e.job_title, e.employment_status, 1
                FROM employees e
                WHERE e.id = :startEmployeeId
                UNION ALL
                SELECT m.id, m.manager_id, m.employee_code, m.full_name, m.job_title, m.employment_status, ac.depth + 1
                FROM employees m
                INNER JOIN ancestor_chain ac ON m.id = ac.manager_id
                WHERE ac.depth < 25
            )
            SELECT id, manager_id, employee_code, full_name, job_title, employment_status, depth
            FROM ancestor_chain
            ORDER BY depth ASC
            """, nativeQuery = true)
    List<Object[]> findManagementChainRaw(@Param("startEmployeeId") UUID startEmployeeId);

    @Query(value = """
            WITH RECURSIVE report_tree (id, manager_id, employee_code, full_name, job_title, employment_status, depth) AS (
                SELECT e.id, e.manager_id, e.employee_code, e.full_name, e.job_title, e.employment_status, 1
                FROM employees e
                WHERE e.manager_id = :rootEmployeeId
                UNION ALL
                SELECT c.id, c.manager_id, c.employee_code, c.full_name, c.job_title, c.employment_status, rt.depth + 1
                FROM employees c
                INNER JOIN report_tree rt ON c.manager_id = rt.id
                WHERE rt.depth < 10
            )
            SELECT id, manager_id, employee_code, full_name, job_title, employment_status, depth
            FROM report_tree
            ORDER BY depth ASC, full_name ASC
            """, nativeQuery = true)
    List<Object[]> findSubtreeReportsRaw(@Param("rootEmployeeId") UUID rootEmployeeId);
}
