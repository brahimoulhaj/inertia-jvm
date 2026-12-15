package com.azayr.inertia;

import java.util.Map;

/**
 * Props merged into every page, the equivalent of Laravel's {@code Inertia::share()}. A page's own
 * prop wins when the keys collide. Wrap expensive values in {@link Inertia#lazy}, so partial
 * reloads that do not ask for them skip the work.
 */
@FunctionalInterface
public interface InertiaSharedProps {

    Map<String, ?> share(InertiaRequest request);
}
