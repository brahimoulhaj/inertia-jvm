package com.azayr.inertia;

/**
 * Answers a Precognition live-validation request with {@code 204 No Content} and
 * {@code Precognition-Success: true}. Create it with {@link Inertia#precognition()}.
 */
public final class InertiaPrecognition implements InertiaResult {

    static final InertiaPrecognition INSTANCE = new InertiaPrecognition();

    private InertiaPrecognition() {
    }
}
