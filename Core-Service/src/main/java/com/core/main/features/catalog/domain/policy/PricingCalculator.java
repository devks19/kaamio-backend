package com.core.main.features.catalog.domain.policy;

import com.core.main.features.catalog.domain.enums.PricingModel;
import com.core.main.features.catalog.infrastructure.persistence.entity.ServiceOfferingEntity;
import com.core.main.shared.exception.ErrorCode;
import com.core.main.shared.exception.ValidationException;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Pure server-side monetary calculation and pricing boundary policy.
 * Always uses exact BigDecimal arithmetic (HALF_UP, scale 2) and never trusts
 * unvalidated client-supplied totals.
 */
public final class PricingCalculator {

    private static final BigDecimal HUNDRED = new BigDecimal("100.00");

    private PricingCalculator() {
    }

    public static void validatePricingBounds(
            PricingModel pricingModel,
            BigDecimal basePrice,
            BigDecimal unitPrice,
            BigDecimal minPrice,
            BigDecimal maxPrice,
            BigDecimal taxRatePercent,
            BigDecimal platformFeePercent,
            int minQuantity,
            int maxQuantity
    ) {
        if (pricingModel == null) {
            throw new ValidationException(ErrorCode.PRICING_VALIDATION_ERROR, "Pricing model is required");
        }
        if (basePrice == null || unitPrice == null || minPrice == null || maxPrice == null) {
            throw new ValidationException(ErrorCode.PRICING_VALIDATION_ERROR, "Price fields cannot be null");
        }
        if (basePrice.signum() < 0 || unitPrice.signum() < 0 || minPrice.signum() < 0) {
            throw new ValidationException(ErrorCode.PRICING_VALIDATION_ERROR, "Prices must be zero or positive");
        }
        if (maxPrice.compareTo(minPrice) < 0) {
            throw new ValidationException(ErrorCode.PRICING_VALIDATION_ERROR, "maxPrice must be greater than or equal to minPrice");
        }
        if (pricingModel == PricingModel.FIXED && (basePrice.compareTo(minPrice) < 0 || basePrice.compareTo(maxPrice) > 0)) {
            throw new ValidationException(ErrorCode.PRICING_VALIDATION_ERROR, "Fixed basePrice must stay within [minPrice, maxPrice]");
        }
        if ((pricingModel == PricingModel.HOURLY || pricingModel == PricingModel.QUANTITY_BASED) && unitPrice.signum() <= 0) {
            throw new ValidationException(ErrorCode.PRICING_VALIDATION_ERROR, pricingModel + " requires positive unitPrice");
        }
        validateRate(taxRatePercent, "taxRatePercent");
        validateRate(platformFeePercent, "platformFeePercent");
        if (minQuantity < 1 || maxQuantity < minQuantity) {
            throw new ValidationException(ErrorCode.PRICING_VALIDATION_ERROR, "Invalid service quantity range");
        }
    }

    public static PricingSnapshot calculate(
            ServiceOfferingEntity service,
            BigDecimal requestedQuantity,
            BigDecimal proposedQuoteAmount
    ) {
        BigDecimal effectiveQty = requestedQuantity != null
                ? requestedQuantity.setScale(2, RoundingMode.HALF_UP)
                : BigDecimal.valueOf(service.getMinQuantity()).setScale(2, RoundingMode.HALF_UP);

        if (effectiveQty.compareTo(BigDecimal.valueOf(service.getMinQuantity())) < 0
                || effectiveQty.compareTo(BigDecimal.valueOf(service.getMaxQuantity())) > 0) {
            throw new ValidationException(
                    ErrorCode.PRICING_VALIDATION_ERROR,
                    "Quantity must be between " + service.getMinQuantity() + " and " + service.getMaxQuantity()
            );
        }

        BigDecimal base = scale(service.getBasePrice());
        BigDecimal unit = scale(service.getUnitPrice());
        BigDecimal min = scale(service.getMinPrice());
        BigDecimal max = scale(service.getMaxPrice());

        BigDecimal subtotal = switch (service.getPricingModel()) {
            case FIXED -> {
                if (proposedQuoteAmount != null) {
                    throw new ValidationException(
                            ErrorCode.PRICING_VALIDATION_ERROR,
                            "Client-supplied quote amount is not allowed for FIXED pricing services"
                    );
                }
                yield base;
            }
            case HOURLY, QUANTITY_BASED -> {
                if (proposedQuoteAmount != null) {
                    throw new ValidationException(
                            ErrorCode.PRICING_VALIDATION_ERROR,
                            "Client-supplied quote amount is not allowed for " + service.getPricingModel() + " services"
                    );
                }
                BigDecimal computed = base.add(unit.multiply(effectiveQty)).setScale(2, RoundingMode.HALF_UP);
                if (computed.compareTo(min) < 0) {
                    computed = min;
                }
                if (computed.compareTo(max) > 0) {
                    throw new ValidationException(
                            ErrorCode.PRICING_VALIDATION_ERROR,
                            "Computed price exceeds maximum allowed price boundary for this service"
                    );
                }
                yield computed;
            }
            case CUSTOM_QUOTE -> {
                if (proposedQuoteAmount == null) {
                    throw new ValidationException(
                            ErrorCode.PRICING_VALIDATION_ERROR,
                            "Custom quote services require a proposedQuoteAmount within permitted bounds"
                    );
                }
                BigDecimal quote = scale(proposedQuoteAmount);
                if (quote.compareTo(min) < 0 || quote.compareTo(max) > 0) {
                    throw new ValidationException(
                            ErrorCode.PRICING_VALIDATION_ERROR,
                            "Custom quote amount must be between " + min + " and " + max
                    );
                }
                yield quote;
            }
        };

        BigDecimal platformFee = subtotal
                .multiply(service.getPlatformFeePercent())
                .divide(HUNDRED, 2, RoundingMode.HALF_UP);
        BigDecimal tax = subtotal.add(platformFee)
                .multiply(service.getTaxRatePercent())
                .divide(HUNDRED, 2, RoundingMode.HALF_UP);
        BigDecimal total = subtotal.add(platformFee).add(tax).setScale(2, RoundingMode.HALF_UP);

        return new PricingSnapshot(
                service.getPricingModel(),
                service.getPricingVersion(),
                service.getCurrency(),
                effectiveQty,
                base,
                unit,
                subtotal,
                platformFee,
                tax,
                total
        );
    }

    private static void validateRate(BigDecimal rate, String fieldName) {
        if (rate == null || rate.signum() < 0 || rate.compareTo(HUNDRED) > 0) {
            throw new ValidationException(ErrorCode.PRICING_VALIDATION_ERROR, fieldName + " must be between 0 and 100");
        }
    }

    private static BigDecimal scale(BigDecimal val) {
        return val.setScale(2, RoundingMode.HALF_UP);
    }

    public record PricingSnapshot(
            PricingModel pricingModel,
            int pricingVersion,
            String currency,
            BigDecimal quantity,
            BigDecimal basePrice,
            BigDecimal unitPrice,
            BigDecimal subtotalAmount,
            BigDecimal platformFeeAmount,
            BigDecimal taxAmount,
            BigDecimal totalAmount
    ) {
    }
}
