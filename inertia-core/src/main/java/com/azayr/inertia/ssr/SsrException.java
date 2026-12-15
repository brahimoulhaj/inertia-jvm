package com.azayr.inertia.ssr;

/** Server-side rendering failed, and the gateway is configured to fail the request. */
public class SsrException extends RuntimeException {

    public SsrException(String message, Throwable cause) {
        super(message, cause);
    }
}
