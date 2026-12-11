package com.customer.main.features.customer.domain.policy;

import com.customer.main.features.customer.domain.enums.CustomerStatus;
import com.customer.main.shared.exception.ConflictException;
import com.customer.main.shared.exception.ErrorCode;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Pure domain invariants for customer lifecycle state transitions and profile completion.
 */
public final class CustomerPolicy {

    private static final Map<CustomerStatus, Set<CustomerStatus>> ALLOWED_TRANSITIONS = createTransitions();

    private CustomerPolicy() {
    }

    private static Map<CustomerStatus, Set<CustomerStatus>> createTransitions() {
        Map<CustomerStatus, Set<CustomerStatus>> map = new EnumMap<>(CustomerStatus.class);
        map.put(CustomerStatus.PROSPECT, EnumSet.of(
                CustomerStatus.ACTIVE,
                CustomerStatus.SUSPENDED,
                CustomerStatus.INACTIVE
        ));
        map.put(CustomerStatus.ACTIVE, EnumSet.of(
                CustomerStatus.SUSPENDED,
                CustomerStatus.INACTIVE
        ));
        map.put(CustomerStatus.SUSPENDED, EnumSet.of(
                CustomerStatus.ACTIVE,
                CustomerStatus.INACTIVE
        ));
        map.put(CustomerStatus.INACTIVE, EnumSet.of(
                CustomerStatus.ACTIVE
        ));
        return map;
    }

    public static void validateStatusTransition(CustomerStatus current, CustomerStatus target) {
        if (current == target) {
            return;
        }
        Set<CustomerStatus> allowed = ALLOWED_TRANSITIONS.getOrDefault(current, Set.of());
        if (!allowed.contains(target)) {
            throw new ConflictException(
                    ErrorCode.INVALID_CUSTOMER_STATE,
                    "Cannot transition customer status from " + current + " to " + target
            );
        }
    }

    public static boolean isProfileComplete(
            String fullName,
            String email,
            String phoneNumber,
            boolean hasActiveAddress
    ) {
        boolean hasName = fullName != null && !fullName.isBlank();
        boolean hasContact = (email != null && !email.isBlank()) || (phoneNumber != null && !phoneNumber.isBlank());
        return hasName && hasContact && hasActiveAddress;
    }
}
