package com.azayr.inertia;

import java.util.Objects;

/**
 * Sends the browser to a URL with a full page visit. Needed for anything outside the Inertia app,
 * such as a payment provider or an OAuth login page.
 */
public record InertiaLocation(String url) implements InertiaResult {

    public InertiaLocation {
        Objects.requireNonNull(url, "url");
    }
}
