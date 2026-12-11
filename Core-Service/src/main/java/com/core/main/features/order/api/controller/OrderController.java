package com.core.main.features.order.api.controller;

import com.core.main.features.order.api.dto.request.AddOrderItemRequest;
import com.core.main.features.order.api.dto.request.OrderTransitionRequest;
import com.core.main.features.order.api.dto.request.UpdateOrderItemRequest;
import com.core.main.features.order.api.dto.response.OrderItemResponse;
import com.core.main.features.order.api.dto.response.OrderResponse;
import com.core.main.features.order.api.dto.response.OrderStatusHistoryResponse;
import com.core.main.features.order.application.service.BookingOrderService;
import com.core.main.features.order.domain.enums.OrderStatus;
import com.core.main.features.order.domain.enums.PaymentStatus;
import com.core.main.shared.response.ApiResponse;
import com.core.main.shared.response.ResponseFactory;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/orders")
@RequiredArgsConstructor
@Tag(name = "Orders & Line Items", description = "Order retrieval, state-machine lifecycle transitions, line item management, and status audit history.")
@SecurityRequirement(name = "bearerAuth")
public class OrderController {

    private final BookingOrderService bookingOrderService;
    private final ResponseFactory responseFactory;

    @GetMapping("/{orderId}")
    @PreAuthorize("@authz.canAccessOrder(authentication, #orderId, T(com.core.main.shared.constants.SecurityConstants).PERMISSION_ORDER_READ)")
    @Operation(summary = "Get order by UUID", description = "Retrieves order totals, snapshots, payment state, assigned provider, and line items.")
    public ResponseEntity<ApiResponse<OrderResponse>> getOrder(
            @Parameter(description = "Order UUID") @PathVariable UUID orderId,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Order retrieved successfully",
                bookingOrderService.getOrder(orderId),
                request
        );
    }

    @GetMapping
    @PreAuthorize("@authz.isAuthenticatedUser(authentication) or hasAuthority('INTERNAL_SERVICE')")
    @Operation(summary = "List orders (paginated)", description = "Lists orders filtered by customer, provider, order status, and payment status.")
    public ResponseEntity<ApiResponse<List<OrderResponse>>> listOrders(
            @Parameter(description = "Filter by customer UUID") @RequestParam(required = false) UUID customerId,
            @Parameter(description = "Filter by assigned provider UUID") @RequestParam(required = false) UUID providerId,
            @Parameter(description = "Filter by order status") @RequestParam(required = false) OrderStatus status,
            @Parameter(description = "Filter by payment status") @RequestParam(required = false) PaymentStatus paymentStatus,
            @ParameterObject Pageable pageable,
            Authentication authentication,
            HttpServletRequest request
    ) {
        Page<OrderResponse> page = bookingOrderService.listOrders(
                customerId, providerId, status, paymentStatus, pageable, authentication
        );
        return responseFactory.paged("Orders retrieved successfully", page, request);
    }

    @GetMapping("/{orderId}/history")
    @PreAuthorize("@authz.canAccessOrder(authentication, #orderId, T(com.core.main.shared.constants.SecurityConstants).PERMISSION_ORDER_READ)")
    @Operation(summary = "Get order status audit history (paginated)", description = "Retrieves state-machine transition audit trail for an order.")
    public ResponseEntity<ApiResponse<List<OrderStatusHistoryResponse>>> getOrderHistory(
            @Parameter(description = "Order UUID") @PathVariable UUID orderId,
            @ParameterObject Pageable pageable,
            HttpServletRequest request
    ) {
        return responseFactory.paged(
                "Order history retrieved successfully",
                bookingOrderService.getOrderHistory(orderId, pageable),
                request
        );
    }

    @PostMapping("/{orderId}/start")
    @PreAuthorize("@authz.canAccessOrder(authentication, #orderId, T(com.core.main.shared.constants.SecurityConstants).PERMISSION_ORDER_TRANSITION)")
    @Operation(summary = "Start assigned order", description = "Transitions order from ASSIGNED to IN_PROGRESS.")
    public ResponseEntity<ApiResponse<OrderResponse>> startOrder(
            @Parameter(description = "Order UUID") @PathVariable UUID orderId,
            @Valid @RequestBody(required = false) OrderTransitionRequest body,
            Authentication authentication,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Order started successfully",
                bookingOrderService.transitionOrderStatus(orderId, OrderStatus.IN_PROGRESS, body, authentication),
                request
        );
    }

    @PostMapping("/{orderId}/complete")
    @PreAuthorize("@authz.canAccessOrder(authentication, #orderId, T(com.core.main.shared.constants.SecurityConstants).PERMISSION_ORDER_TRANSITION)")
    @Operation(summary = "Complete order", description = "Transitions order from IN_PROGRESS to COMPLETED and updates provider active assignment count.")
    public ResponseEntity<ApiResponse<OrderResponse>> completeOrder(
            @Parameter(description = "Order UUID") @PathVariable UUID orderId,
            @Valid @RequestBody(required = false) OrderTransitionRequest body,
            Authentication authentication,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Order completed successfully",
                bookingOrderService.transitionOrderStatus(orderId, OrderStatus.COMPLETED, body, authentication),
                request
        );
    }

    @PostMapping("/{orderId}/reject")
    @PreAuthorize("@authz.hasPermission(authentication, T(com.core.main.shared.constants.SecurityConstants).PERMISSION_ORDER_TRANSITION)")
    @Operation(summary = "Reject order", description = "Transitions order into terminal REJECTED state.")
    public ResponseEntity<ApiResponse<OrderResponse>> rejectOrder(
            @Parameter(description = "Order UUID") @PathVariable UUID orderId,
            @Valid @RequestBody(required = false) OrderTransitionRequest body,
            Authentication authentication,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Order rejected successfully",
                bookingOrderService.transitionOrderStatus(orderId, OrderStatus.REJECTED, body, authentication),
                request
        );
    }

    @GetMapping("/{orderId}/items")
    @PreAuthorize("@authz.canAccessOrder(authentication, #orderId, T(com.core.main.shared.constants.SecurityConstants).PERMISSION_ORDER_READ)")
    @Operation(summary = "List order line items", description = "Retrieves itemized pricing breakdown for an order.")
    public ResponseEntity<ApiResponse<List<OrderItemResponse>>> listOrderItems(
            @Parameter(description = "Order UUID") @PathVariable UUID orderId,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Order items retrieved successfully",
                bookingOrderService.listOrderItems(orderId),
                request
        );
    }

    @PostMapping("/{orderId}/items")
    @PreAuthorize("@authz.canAccessOrder(authentication, #orderId, T(com.core.main.shared.constants.SecurityConstants).PERMISSION_BOOKING_WRITE)")
    @Operation(summary = "Add order line item", description = "Appends a catalog service item and recalculates order totals.")
    public ResponseEntity<ApiResponse<OrderResponse>> addOrderItem(
            @Parameter(description = "Order UUID") @PathVariable UUID orderId,
            @Valid @RequestBody AddOrderItemRequest body,
            Authentication authentication,
            HttpServletRequest request
    ) {
        return responseFactory.created(
                "Order item added successfully",
                bookingOrderService.addOrderItem(orderId, body, authentication),
                request
        );
    }

    @PatchMapping("/{orderId}/items/{itemId}")
    @PreAuthorize("@authz.canAccessOrder(authentication, #orderId, T(com.core.main.shared.constants.SecurityConstants).PERMISSION_BOOKING_WRITE)")
    @Operation(summary = "Update order line item", description = "Updates item quantity/notes and recalculates order totals.")
    public ResponseEntity<ApiResponse<OrderResponse>> updateOrderItem(
            @Parameter(description = "Order UUID") @PathVariable UUID orderId,
            @Parameter(description = "Order item UUID") @PathVariable UUID itemId,
            @Valid @RequestBody UpdateOrderItemRequest body,
            Authentication authentication,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Order item updated successfully",
                bookingOrderService.updateOrderItem(orderId, itemId, body, authentication),
                request
        );
    }

    @DeleteMapping("/{orderId}/items/{itemId}")
    @PreAuthorize("@authz.canAccessOrder(authentication, #orderId, T(com.core.main.shared.constants.SecurityConstants).PERMISSION_BOOKING_WRITE)")
    @Operation(summary = "Remove order line item", description = "Removes a line item from the order and returns the recalculated order.")
    public ResponseEntity<ApiResponse<OrderResponse>> removeOrderItem(
            @Parameter(description = "Order UUID") @PathVariable UUID orderId,
            @Parameter(description = "Order item UUID") @PathVariable UUID itemId,
            Authentication authentication,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Order item removed successfully",
                bookingOrderService.removeOrderItem(orderId, itemId, authentication),
                request
        );
    }
}
