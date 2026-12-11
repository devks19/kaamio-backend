package com.customer.main.features.address.domain.policy;

import com.customer.main.shared.exception.ErrorCode;
import com.customer.main.shared.exception.ValidationException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AddressValidationPolicyTest {

    @Test
    void acceptsNullOrValidCoordinatePairsAndComputesBoundingBox() {
        assertThatCode(() -> AddressValidationPolicy.validateCoordinates(null, null)).doesNotThrowAnyException();
        assertThatCode(() -> AddressValidationPolicy.validateCoordinates(12.9716, 77.5946)).doesNotThrowAnyException();

        AddressValidationPolicy.BoundingBox box = AddressValidationPolicy.computeBoundingBox(12.9716, 77.5946, 10.0);
        assertThat(box.minLat()).isLessThan(12.9716);
        assertThat(box.maxLat()).isGreaterThan(12.9716);
        assertThat(box.minLon()).isLessThan(77.5946);
        assertThat(box.maxLon()).isGreaterThan(77.5946);
    }

    @Test
    void rejectsIncompleteOrOutOfRangeCoordinatesAndRadius() {
        assertThatThrownBy(() -> AddressValidationPolicy.validateCoordinates(12.97, null))
                .isInstanceOf(ValidationException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_COORDINATES);

        assertThatThrownBy(() -> AddressValidationPolicy.validateCoordinates(91.0, 77.5))
                .isInstanceOf(ValidationException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_COORDINATES);

        assertThatThrownBy(() -> AddressValidationPolicy.validateCoordinates(12.9, -181.0))
                .isInstanceOf(ValidationException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_COORDINATES);

        assertThatThrownBy(() -> AddressValidationPolicy.computeBoundingBox(12.9, 77.5, 600.0))
                .isInstanceOf(ValidationException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_COORDINATES);
    }
}
