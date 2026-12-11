package com.core.main.features.order.application.port;

import java.util.UUID;

public interface OrderProviderReleasePort {

    void releaseActiveAssignmentForOrder(UUID orderId, String finalAssignmentStatus);
}
