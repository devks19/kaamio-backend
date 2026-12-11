package com.customer.main.features.customer.infrastructure.persistence.repository;

import com.customer.main.features.customer.api.dto.response.CustomerSummaryResponse;
import com.customer.main.features.customer.domain.enums.CustomerStatus;
import com.customer.main.features.customer.domain.enums.CustomerType;
import com.customer.main.features.customer.infrastructure.persistence.entity.CustomerEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface JpaCustomerRepository extends JpaRepository<CustomerEntity, UUID> {

    boolean existsByEmailIgnoreCase(String email);

    boolean existsByEmailIgnoreCaseAndIdNot(String email, UUID id);

    boolean existsByIdAndAuthUserId(UUID customerId, UUID authUserId);

    boolean existsByAuthUserIdAndPrimaryForAccountTrueAndIdNot(UUID authUserId, UUID excludeCustomerId);

    Optional<CustomerEntity> findByCustomerCodeIgnoreCase(String customerCode);

    List<CustomerEntity> findByAuthUserIdOrderByPrimaryForAccountDescCreatedAtAsc(UUID authUserId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM CustomerEntity c WHERE c.id = :customerId")
    Optional<CustomerEntity> findByIdForUpdate(@Param("customerId") UUID customerId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE CustomerEntity c SET c.primaryForAccount = false WHERE c.authUserId = :authUserId AND c.id <> :customerId")
    int clearPrimaryForAccountExcept(@Param("authUserId") UUID authUserId, @Param("customerId") UUID customerId);

    @Query(value = "SELECT nextval('customer_code_seq')", nativeQuery = true)
    Long nextCustomerCodeSequence();

    @Query(
            value = """
                    SELECT new com.customer.main.features.customer.api.dto.response.CustomerSummaryResponse(
                        c.id, c.authUserId, c.customerCode, c.customerType,
                        c.fullName, c.companyName, c.email, c.phoneNumber,
                        c.status, c.accountStatus, c.profileCompleted, c.primaryForAccount
                    )
                    FROM CustomerEntity c
                    WHERE (:hasStatus = false OR c.status = :status)
                      AND (:hasType = false OR c.customerType = :customerType)
                      AND (:hasLinkedFilter = false
                           OR (:linkedOnly = true AND c.authUserId IS NOT NULL)
                           OR (:linkedOnly = false AND c.authUserId IS NULL))
                      AND (:hasSearch = false
                           OR LOWER(c.fullName) LIKE :searchPattern
                           OR LOWER(COALESCE(c.companyName, '')) LIKE :searchPattern
                           OR LOWER(c.customerCode) LIKE :searchPattern
                           OR LOWER(COALESCE(c.email, '')) LIKE :searchPattern
                           OR COALESCE(c.phoneNumber, '') LIKE :searchPattern)
                    """,
            countQuery = """
                    SELECT COUNT(c.id)
                    FROM CustomerEntity c
                    WHERE (:hasStatus = false OR c.status = :status)
                      AND (:hasType = false OR c.customerType = :customerType)
                      AND (:hasLinkedFilter = false
                           OR (:linkedOnly = true AND c.authUserId IS NOT NULL)
                           OR (:linkedOnly = false AND c.authUserId IS NULL))
                      AND (:hasSearch = false
                           OR LOWER(c.fullName) LIKE :searchPattern
                           OR LOWER(COALESCE(c.companyName, '')) LIKE :searchPattern
                           OR LOWER(c.customerCode) LIKE :searchPattern
                           OR LOWER(COALESCE(c.email, '')) LIKE :searchPattern
                           OR COALESCE(c.phoneNumber, '') LIKE :searchPattern)
                    """
    )
    Page<CustomerSummaryResponse> searchCustomerSummaries(
            @Param("hasStatus") boolean hasStatus,
            @Param("status") CustomerStatus status,
            @Param("hasType") boolean hasType,
            @Param("customerType") CustomerType customerType,
            @Param("hasLinkedFilter") boolean hasLinkedFilter,
            @Param("linkedOnly") boolean linkedOnly,
            @Param("hasSearch") boolean hasSearch,
            @Param("searchPattern") String searchPattern,
            Pageable pageable
    );
}
