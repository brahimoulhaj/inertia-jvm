package com.azayr.inertia.spring;

import com.azayr.inertia.InertiaRequest;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Controller method parameter for Inertia Precognition (live validation).
 *
 * <pre>{@code
 * @PostMapping("/users")
 * InertiaRedirect store(@Valid @RequestBody UserForm form, BindingResult result, Precognition precognition) {
 *     if (precognition.shouldValidate("email") && !result.hasFieldErrors("email") && users.exists(form.email())) {
 *         result.rejectValue("email", "taken", "Already taken");
 *     }
 *     if (result.hasErrors()) {
 *         return Inertia.back().errors(InertiaErrors.from(result));
 *     }
 *     precognition.finish();
 *     users.create(form);
 *     return Inertia.redirect("/users").flash("message", "User created");
 * }
 * }</pre>
 */
public final class Precognition {

    private final InertiaRequest request;

    Precognition(InertiaRequest request) {
        this.request = Objects.requireNonNull(request, "request");
    }

    /** Whether this request is a Precognition live-validation request ({@code Precognition: true}). */
    public boolean isActive() {
        return request.isPrecognition();
    }

    /** Field names listed in {@code Precognition-Validate-Only}, or empty when all fields apply. */
    public List<String> fields() {
        return request.precognitionFields();
    }

    /**
     * Whether {@code field} should be validated. Always {@code true} on normal submissions or when
     * {@code Precognition-Validate-Only} is absent. Use it to skip expensive checks (such as database
     * uniqueness queries) while the user is editing another field.
     */
    public boolean shouldValidate(String field) {
        return request.shouldValidate(field);
    }

    /**
     * Ends a Precognition request as valid ({@code 204 No Content} with {@code Precognition-Success: true})
     * so that side effects below this call do not run. Does nothing on normal requests.
     */
    public void finish() {
        if (isActive()) {
            throw new PrecognitionSuccessException();
        }
    }

    /**
     * Ends the request with a single validation error. Sends {@code 422} JSON for Precognition and
     * {@code useHttp} clients (or {@code 204} if filtered out by {@code Precognition-Validate-Only}),
     * and redirects back with session errors for Inertia page visits.
     */
    public void fail(String field, String message) {
        fail(Map.of(Objects.requireNonNull(field, "field"), Objects.requireNonNull(message, "message")));
    }

    /**
     * Ends the request with validation errors. Useful in {@code @RestController} methods whose return
     * type is a DTO rather than {@code InertiaResult}.
     */
    public void fail(Map<String, ?> errors) {
        throw new ValidationFailedException(Objects.requireNonNull(errors, "errors"));
    }

    static final class PrecognitionSuccessException extends RuntimeException {
        PrecognitionSuccessException() {
            super(null, null, false, false);
        }
    }

    static final class ValidationFailedException extends RuntimeException {
        final Map<String, ?> errors;

        ValidationFailedException(Map<String, ?> errors) {
            super(null, null, false, false);
            this.errors = errors;
        }
    }
}
