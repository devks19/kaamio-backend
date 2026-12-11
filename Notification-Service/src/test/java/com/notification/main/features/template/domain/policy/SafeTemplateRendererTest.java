package com.notification.main.features.template.domain.policy;

import com.notification.main.shared.exception.ErrorCode;
import com.notification.main.shared.exception.ValidationException;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SafeTemplateRendererTest {

    @Test
    void extractsAndRendersSafePlaceholdersWithOptionalHtmlEscaping() {
        String body = "Hello {{recipientName}},\nYour booking {{ bookingId }} is {{status}}.";
        SafeTemplateRenderer.validateTemplateSyntax("Booking {{status}}", body);

        Set<String> vars = SafeTemplateRenderer.extractVariables("Booking {{status}}", body);
        assertThat(vars).containsExactly("status", "recipientName", "bookingId");

        String rendered = SafeTemplateRenderer.render(
                body,
                vars,
                Map.of("recipientName", "Alice <script>", "bookingId", "BK-101", "status", "CONFIRMED"),
                true
        );
        assertThat(rendered).contains("Alice &lt;script&gt;").contains("BK-101").contains("CONFIRMED");
    }

    @Test
    void rejectsMissingVariablesAndUnsafeExpressions() {
        assertThatThrownBy(() -> SafeTemplateRenderer.render(
                "Hello {{recipientName}}, code {{token}}",
                Set.of("recipientName", "token"),
                Map.of("recipientName", "Alice"),
                false
        )).isInstanceOf(ValidationException.class)
                .extracting(ex -> ((ValidationException) ex).getErrorCode())
                .isEqualTo(ErrorCode.TEMPLATE_VARIABLE_MISSING);

        assertThatThrownBy(() -> SafeTemplateRenderer.validateTemplateSyntax(
                "Hi", "Hello ${T(java.lang.Runtime).getRuntime()}"
        )).isInstanceOf(ValidationException.class)
                .extracting(ex -> ((ValidationException) ex).getErrorCode())
                .isEqualTo(ErrorCode.TEMPLATE_RENDER_ERROR);
    }
}
