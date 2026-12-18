package com.azayr.inertia.ssr;

import com.azayr.inertia.InertiaRequest;

import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;

/** Renders pages on the server. An empty result makes the client render the page instead. */
@FunctionalInterface
public interface SsrGateway {

    Optional<SsrMarkup> render(InertiaRequest request, String pageJson);

    static SsrGateway disabled() {
        return (request, pageJson) -> Optional.empty();
    }

    /** Checks whether the SSR runtime is reachable and ready to render pages. */
    default boolean isHealthy() {
        return true;
    }

    /** Optional diagnostic metrics for health checks (such as GraalJS pool stats). */
    default Map<String, Object> healthDetails() {
        return Map.of();
    }

    /** A gateway that leaves matching requests to the client. */
    default SsrGateway except(Predicate<InertiaRequest> excluded) {
        SsrGateway self = this;
        return new SsrGateway() {
            @Override
            public Optional<SsrMarkup> render(InertiaRequest request, String pageJson) {
                return excluded.test(request) ? Optional.empty() : self.render(request, pageJson);
            }

            @Override
            public boolean isHealthy() {
                return self.isHealthy();
            }

            @Override
            public Map<String, Object> healthDetails() {
                return self.healthDetails();
            }
        };
    }
}
