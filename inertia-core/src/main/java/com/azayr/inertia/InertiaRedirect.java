package com.azayr.inertia;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Redirects within the app, optionally carrying validation errors and flash data to the next page.
 * Create it with {@link Inertia#redirect} or {@link Inertia#back}.
 */
public final class InertiaRedirect implements InertiaResult {

    static final String DEFAULT_BAG = "default";

    final String url;
    final boolean back;
    final Map<String, Object> flash = new LinkedHashMap<>();
    final Map<String, Map<String, List<String>>> errors = new LinkedHashMap<>();
    boolean clearHistory;
    boolean preserveFragment;

    InertiaRedirect(String url, boolean back) {
        this.url = url;
        this.back = back;
    }

    /** Adds flash data to the next page. The value must be serializable if sessions are persisted. */
    public InertiaRedirect flash(String key, Object value) {
        flash.put(key, value);
        return this;
    }

    /** Adds a validation error for a field. Nested fields use dots: {@code address.city}. */
    public InertiaRedirect error(String field, String message) {
        bag(DEFAULT_BAG).computeIfAbsent(field, k -> new ArrayList<>()).add(message);
        return this;
    }

    /** Adds validation errors. Each value is one message or a collection of messages. */
    public InertiaRedirect errors(Map<String, ?> errors) {
        return errors(DEFAULT_BAG, errors);
    }

    /** Adds validation errors to a named bag. Most apps want the client's {@code errorBag} option instead. */
    public InertiaRedirect errors(String bag, Map<String, ?> errors) {
        Map<String, List<String>> target = bag(bag);
        errors.forEach((field, value) -> {
            List<String> messages = target.computeIfAbsent(field, k -> new ArrayList<>());
            if (value instanceof Collection<?> many) {
                many.forEach(message -> messages.add(String.valueOf(message)));
            } else {
                messages.add(String.valueOf(value));
            }
        });
        return this;
    }

    /** Makes the client discard its encrypted history state, typically after logout. */
    public InertiaRedirect clearHistory() {
        this.clearHistory = true;
        return this;
    }

    /** Keeps the URL fragment of the original request on the page redirected to. */
    public InertiaRedirect preserveFragment() {
        this.preserveFragment = true;
        return this;
    }

    private Map<String, List<String>> bag(String name) {
        return errors.computeIfAbsent(name, k -> new LinkedHashMap<>());
    }
}
