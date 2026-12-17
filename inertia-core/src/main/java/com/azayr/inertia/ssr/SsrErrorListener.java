package com.azayr.inertia.ssr;

import com.azayr.inertia.InertiaRequest;

/** Receives notifications when server-side rendering fails and falls back to the client. */
@FunctionalInterface
public interface SsrErrorListener {

    void onError(InertiaRequest request, Throwable error);
}
