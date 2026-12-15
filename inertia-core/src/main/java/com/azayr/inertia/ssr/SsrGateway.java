package com.azayr.inertia.ssr;

import com.azayr.inertia.InertiaRequest;

import java.util.Optional;
import java.util.function.Predicate;

/** Renders pages on the server. An empty result makes the client render the page instead. */
@FunctionalInterface
public interface SsrGateway {

    Optional<SsrMarkup> render(InertiaRequest request, String pageJson);

    static SsrGateway disabled() {
        return (request, pageJson) -> Optional.empty();
    }

    /** A gateway that leaves matching requests to the client. */
    default SsrGateway except(Predicate<InertiaRequest> excluded) {
        return (request, pageJson) -> excluded.test(request) ? Optional.empty() : render(request, pageJson);
    }
}
