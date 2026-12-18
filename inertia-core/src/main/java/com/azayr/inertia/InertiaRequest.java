package com.azayr.inertia;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The view of an HTTP request the protocol needs. Implement it to support another web framework.
 */
public interface InertiaRequest {

    /** The HTTP method, in upper case. */
    String method();

    /** The first value of the header, or {@code null} when absent. Names are case-insensitive. */
    String header(String name);

    /** Path (context path included) and query string, e.g. {@code /users?page=2}. */
    String url();

    /** Absolute URL of the request, including the query string. */
    String fullUrl();

    /** Path the application is mounted on: empty, or starting with a slash and not ending with one. */
    default String contextPath() {
        return "";
    }

    /** Storage that survives a redirect. */
    InertiaSession session();

    /** The underlying framework request, or {@code null} when it is not of the given type. */
    default <T> T unwrap(Class<T> type) {
        return null;
    }

    /** Whether the Inertia client made this request. */
    default boolean isInertia() {
        return "true".equalsIgnoreCase(header(InertiaHeaders.INERTIA));
    }

    /** Whether the client is prefetching the page. */
    default boolean isPrefetch() {
        return "prefetch".equalsIgnoreCase(header("Purpose"));
    }

    /** Whether the client is asking for live validation (Precognition) without running side effects. */
    default boolean isPrecognition() {
        return "true".equalsIgnoreCase(header(InertiaHeaders.PRECOGNITION));
    }

    /**
     * Field names listed in {@code Precognition-Validate-Only}, or empty when absent or blank
     * (meaning every field should be validated).
     */
    default List<String> precognitionFields() {
        String value = header(InertiaHeaders.PRECOGNITION_VALIDATE_ONLY);
        if (value == null || value.isBlank()) {
            return List.of();
        }
        List<String> fields = new ArrayList<>();
        for (String part : value.split(",")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                fields.add(trimmed);
            }
        }
        return List.copyOf(fields);
    }

    /**
     * Whether {@code field} should be validated for this request. Always {@code true} outside
     * Precognition or when {@code Precognition-Validate-Only} is absent. Supports dot paths and
     * {@code *} wildcards (e.g. {@code items.*.name}).
     */
    default boolean shouldValidate(String field) {
        if (!isPrecognition()) {
            return true;
        }
        List<String> only = precognitionFields();
        if (only.isEmpty()) {
            return true;
        }
        for (String pattern : only) {
            if (matchesField(field, pattern)) {
                return true;
            }
        }
        return false;
    }

    /** Whether the client explicitly accepts JSON (for example, Inertia's {@code useHttp} helper). */
    default boolean wantsJson() {
        String accept = header("Accept");
        return accept != null && accept.toLowerCase(Locale.ROOT).contains("application/json");
    }

    /** All request headers (lowercased names), used by Inertia DevTools when enabled. */
    default Map<String, String> headers() {
        return Map.of();
    }

    /** Matched route URI pattern (for example {@code /users/{id}}), or empty when unavailable. */
    default String routeUri() {
        return "";
    }

    /** Matched controller or handler identifier, or {@code null} when unavailable. */
    default String routeAction() {
        return null;
    }

    private static boolean matchesField(String field, String pattern) {
        if (field.equals(pattern) || field.startsWith(pattern + ".")) {
            return true;
        }
        if (!pattern.contains("*")) {
            return false;
        }
        String[] fieldParts = field.split("\\.", -1);
        String[] patternParts = pattern.split("\\.", -1);
        if (fieldParts.length < patternParts.length) {
            return false;
        }
        for (int i = 0; i < patternParts.length; i++) {
            if (!"*".equals(patternParts[i]) && !patternParts[i].equals(fieldParts[i])) {
                return false;
            }
        }
        return true;
    }
}
