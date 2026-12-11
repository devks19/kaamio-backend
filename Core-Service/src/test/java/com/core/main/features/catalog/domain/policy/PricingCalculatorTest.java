package com.core.main.features.catalog.domain.policy;

import com.core.main.features.catalog.domain.enums.PricingModel;
import com.core.main.features.catalog.infrastructure.persistence.entity.ServiceOfferingEntity;
import com.core.main.shared.exception.ErrorCode;
import com.core.main.shared.exception.ValidationException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PricingCalculatorTest {

    @Test
    void calculatesExactBigDecimalTotalsForFixedHourlyAndCustomQuotes() {
        ServiceOfferingEntity hourly = buildService(PricingModel.HOURLY, "100.00", "250.00", "100.00", "2000.00", "18.00", "10.00");
        PricingCalculator.PricingSnapshot snap = PricingCalculator.calculate(hourly, new BigDecimal("2.00"), null);

        // subtotal = 100 + 250 * 2 = 600.00; fee = 10% = 60.00; tax = 18% of 660 = 118.80; total = 778.80
        assertThat(snap.subtotalAmount()).isEqualByComparingTo("600.00");
        assertThat(snap.platformFeeAmount()).isEqualByComparingTo("60.00");
        assertThat(snap.taxAmount()).isEqualByComparingTo("118.80");
        assertThat(snap.totalAmount()).isEqualByComparingTo("778.80");

        ServiceOfferingEntity custom = buildService(PricingModel.CUSTOM_QUOTE, "0.00", "0.00", "500.00", "5000.00", "0.00", "5.00");
        PricingCalculator.PricingSnapshot customSnap = PricingCalculator.calculate(custom, BigDecimal.ONE, new BigDecimal("1200.00"));
        assertThat(customSnap.subtotalAmount()).isEqualByComparingTo("1200.00");
        assertThat(customSnap.totalAmount()).isEqualByComparingTo("1260.00");
    }

    @Test
    void rejectsOutOfBoundsCustomQuotesAndTamperedClientQuotes() {
        ServiceOfferingEntity fixed = buildService(PricingModel.FIXED, "500.00", "0.00", "100.00", "1000.00", "0.00", "0.00");
        assertThatThrownBy(() -> PricingCalculator.calculate(fixed, BigDecimal.ONE, new BigDecimal("1.00")))
                .isInstanceOf(ValidationException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.PRICING_VALIDATION_ERROR);

        ServiceOfferingEntity custom = buildService(PricingModel.CUSTOM_QUOTE, "0.00", "0.00", "500.00", "5000.00", "0.00", "0.00");
        assertThatThrownBy(() -> PricingCalculator.calculate(custom, BigDecimal.ONE, new BigDecimal("499.99")))
                .isInstanceOf(ValidationException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.PRICING_VALIDATION_ERROR);
    }

    private ServiceOfferingEntity buildService(
            PricingModel model,
            String base,
            String unit,
            String min,
            String max,
            String tax,
            String fee
    ) {
        ServiceOfferingEntity e = new ServiceOfferingEntity();
        e.setPricingModel(model);
        e.setCurrency("INR");
        e.setBasePrice(new BigDecimal(base));
        e.setUnitPrice(new BigDecimal(unit));
        e.setMinPrice(new BigDecimal(min));
        e.setMaxPrice(new BigDecimal(max));
        e.setTaxRatePercent(new BigDecimal(tax));
        e.setPlatformFeePercent(new BigDecimal(fee));
        e.setPricingVersion(1);
        e.setMinQuantity(1);
        e.setMaxQuantity(20);
        return e;
    }
}
