package com.core.main.features.order.api.controller;

import com.core.main.features.order.api.dto.request.CancelBookingRequest;
import com.core.main.features.order.api.dto.request.CreateBookingRequest;
import com.core.main.features.order.api.dto.response.BookingResponse;
import com.core.main.features.order.application.service.BookingOrderService;
import com.core.main.features.order.domain.enums.BookingStatus;
import com.core.main.shared.constants.SecurityConstants;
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
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/bookings")
@RequiredArgsConstructor
@Tag(name = "Bookings", description = "Idempotent service booking creation, confirmation, cancellation, and overdue booking expiration.")
@SecurityRequirement(name = "bearerAuth")
public class BookingController {

    private final BookingOrderService bookingOrderService;
    private final ResponseFactory responseFactory;

    @PostMapping
    @PreAuthorize("@authz.isAuthenticatedUser(authentication) or hasAuthority('INTERNAL_SERVICE')")
    @Operation(summary = "Create booking", description = "Validates time window/availability, captures immutable server-side pricing snapshot, creates initial order, and supports idempotent retries via `Idempotency-Key`.")
    public ResponseEntity<ApiResponse<BookingResponse>> createBooking(
            @Parameter(description = "Optional client idempotency key to prevent duplicate bookings on retry", example = "booking-req-987654")
            @RequestHeader(value = SecurityConstants.HEADER_IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            Authentication authentication,
            @Valid @RequestBody CreateBookingRequest body,
            HttpServletRequest request
    ) {
        return responseFactory.created(
                "Booking created successfully",
                bookingOrderService.createBooking(body, idempotencyKey, authentication),
                request
        );
    }

    @GetMapping("/{bookingId}")
    @PreAuthorize("@authz.canAccessBooking(authentication, #bookingId, T(com.core.main.shared.constants.SecurityConstants).PERMISSION_BOOKING_READ)")
    @Operation(summary = "Get booking by UUID", description = "Retrieves booking details and captured order/pricing summary.")
    public ResponseEntity<ApiResponse<BookingResponse>> getBooking(
            @Parameter(description = "Booking UUID") @PathVariable UUID bookingId,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Booking retrieved successfully",
                bookingOrderService.getBooking(bookingId),
                request
        );
    }

    @GetMapping
    @PreAuthorize("@authz.isAuthenticatedUser(authentication) or hasAuthority('INTERNAL_SERVICE')")
    @Operation(summary = "List bookings (paginated)", description = "Lists bookings filtered optionally by customer UUID and booking status.")
    public ResponseEntity<ApiResponse<List<BookingResponse>>> listBookings(
            @Parameter(description = "Filter by customer UUID") @RequestParam(required = false) UUID customerId,
            @Parameter(description = "Filter by booking status") @RequestParam(required = false) BookingStatus status,
            @ParameterObject Pageable pageable,
            Authentication authentication,
            HttpServletRequest request
    ) {
        Page<BookingResponse> page = bookingOrderService.listBookings(customerId, status, pageable, authentication);
        return responseFactory.paged("Bookings retrieved successfully", page, request);
    }

    @PostMapping("/{bookingId}/confirm")
    @PreAuthorize("@authz.hasPermission(authentication, T(com.core.main.shared.constants.SecurityConstants).PERMISSION_BOOKING_WRITE)")
    @Operation(summary = "Confirm booking", description = "Transitions booking and associated order from REQUESTED to CONFIRMED.")
    public ResponseEntity<ApiResponse<BookingResponse>> confirmBooking(
            @Parameter(description = "Booking UUID") @PathVariable UUID bookingId,
            Authentication authentication,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Booking confirmed successfully",
                bookingOrderService.confirmBooking(bookingId, authentication),
                request
        );
    }

    @PostMapping("/{bookingId}/cancel")
    @PreAuthorize("@authz.canAccessBooking(authentication, #bookingId, T(com.core.main.shared.constants.SecurityConstants).PERMISSION_BOOKING_WRITE)")
    @Operation(summary = "Cancel booking", description = "Cancels booking and transitions order according to policy rules.")
    public ResponseEntity<ApiResponse<BookingResponse>> cancelBooking(
            @Parameter(description = "Booking UUID") @PathVariable UUID bookingId,
            @Valid @RequestBody(required = false) CancelBookingRequest body,
            Authentication authentication,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Booking cancelled successfully",
                bookingOrderService.cancelBooking(bookingId, body, authentication),
                request
        );
    }

    @PostMapping("/expire-overdue")
    @PreAuthorize("@authz.hasPermission(authentication, T(com.core.main.shared.constants.SecurityConstants).PERMISSION_BOOKING_WRITE)")
    @Operation(summary = "Expire overdue bookings", description = "Administrative job trigger to expire past-due unconfirmed bookings.")
    public ResponseEntity<ApiResponse<Map<String, Integer>>> expireOverdueBookings(HttpServletRequest request) {
        int expired = bookingOrderService.expireOverdueBookings();
        return responseFactory.ok(
                "Overdue bookings expired successfully",
                Map.of("expiredCount", expired),
                request
        );
    }
}
