package com.notification.main.features.template.domain.policy;

import com.notification.main.shared.exception.ErrorCode;
import com.notification.main.shared.exception.ValidationException;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Strict, sandbox-safe {{placeholder}} template validator and renderer.
 * Does NOT evaluate scripts, SpEL, reflections, or nested expressions.
 */
public final class SafeTemplateRenderer {

    private static final Pattern PLACEHOLDER_PATTERN = Pattern.compile("\\{\\{\\s*([a-zA-Z0-9_.-]+)\\s*\\}\\}");
    private static final Pattern UNSAFE_EXPRESSION_PATTERN = Pattern.compile("(\\$\\{|#\\{|<%|<script\\b)", Pattern.CASE_INSENSITIVE);

    private SafeTemplateRenderer() {
    }

    public static void validateTemplateSyntax(String subjectTemplate, String bodyTemplate) {
        if (bodyTemplate == null || bodyTemplate.isBlank()) {
            throw new ValidationException(ErrorCode.TEMPLATE_RENDER_ERROR, "Template body cannot be blank");
        }
        assertNoUnsafeExpressions(subjectTemplate);
        assertNoUnsafeExpressions(bodyTemplate);
    }

    public static Set<String> extractVariables(String subjectTemplate, String bodyTemplate) {
        Set<String> vars = new LinkedHashSet<>();
        collectVariables(subjectTemplate, vars);
        collectVariables(bodyTemplate, vars);
        return Collections.unmodifiableSet(vars);
    }

    public static String render(
            String template,
            Set<String> requiredVariables,
            Map<String, ?> suppliedVariables,
            boolean htmlEscapeValues
    ) {
        if (template == null) {
            return null;
        }
        validateTemplateSyntax("ok", template);
        Map<String, ?> vars = suppliedVariables != null ? suppliedVariables : Map.of();

        if (requiredVariables != null) {
            for (String req : requiredVariables) {
                if (!req.isBlank() && !hasNonNullValue(vars, req)) {
                    throw new ValidationException(
                            ErrorCode.TEMPLATE_VARIABLE_MISSING,
                            "Missing required template variable: " + req
                    );
                }
            }
        }

        Matcher matcher = PLACEHOLDER_PATTERN.matcher(template);
        StringBuilder sb = new StringBuilder();
        while (matcher.find()) {
            String key = matcher.group(1);
            if (!hasNonNullValue(vars, key)) {
                throw new ValidationException(
                        ErrorCode.TEMPLATE_VARIABLE_MISSING,
                        "Missing template variable value for '{{" + key + "}}'"
                );
            }
            String replacement = String.valueOf(vars.get(key));
            if (htmlEscapeValues) {
                replacement = escapeHtml(replacement);
            }
            matcher.appendReplacement(sb, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    private static boolean hasNonNullValue(Map<String, ?> vars, String key) {
        return vars.containsKey(key) && vars.get(key) != null;
    }

    private static void collectVariables(String text, Set<String> out) {
        if (text == null || text.isBlank()) {
            return;
        }
        Matcher matcher = PLACEHOLDER_PATTERN.matcher(text);
        while (matcher.find()) {
            out.add(matcher.group(1));
        }
    }

    private static void assertNoUnsafeExpressions(String text) {
        if (text != null && UNSAFE_EXPRESSION_PATTERN.matcher(text).find()) {
            throw new ValidationException(
                    ErrorCode.TEMPLATE_RENDER_ERROR,
                    "Template contains forbidden dynamic expression syntax"
            );
        }
    }

    private static String escapeHtml(String value) {
        return value
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#x27;");
    }
}
