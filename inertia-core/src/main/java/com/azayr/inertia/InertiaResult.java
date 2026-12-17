package com.azayr.inertia;

/** What a controller may return. Create instances with the factory methods of {@link Inertia}. */
public sealed interface InertiaResult permits InertiaResponse, InertiaRedirect, InertiaLocation, InertiaPrecognition {
}
