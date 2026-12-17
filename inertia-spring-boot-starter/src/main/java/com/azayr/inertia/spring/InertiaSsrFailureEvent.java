package com.azayr.inertia.spring;

import com.azayr.inertia.InertiaRequest;

/**
 * Spring application event published whenever server-side rendering fails.
 *
 * <pre>{@code
 * @EventListener
 * void onSsrFailure(InertiaSsrFailureEvent event) {
 *     metrics.increment("inertia.ssr.failures");
 * }
 * }</pre>
 */
public record InertiaSsrFailureEvent(InertiaRequest request, Throwable error) {
}
