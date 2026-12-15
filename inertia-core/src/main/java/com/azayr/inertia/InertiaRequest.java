package com.azayr.inertia;

/**
 * The view of an HTTP request the protocol needs. Implement it to support another web framework.
 */
public interface InertiaRequest {

    /** The HTTP method, in upper case. */
    String method();

    /** The first value of the header, or {@code null} when absent. Names are case-insensitive. */
    String header(String name);

    /** Path (context path included) and query string, e.g. {@code /users?page=2}. */
    String url();

    /** Absolute URL of the request, including the query string. */
    String fullUrl();

    /** Path the application is mounted on: empty, or starting with a slash and not ending with one. */
    default String contextPath() {
        return "";
    }

    /** Storage that survives a redirect. */
    InertiaSession session();

    /** The underlying framework request, or {@code null} when it is not of the given type. */
    default <T> T unwrap(Class<T> type) {
        return null;
    }

    /** Whether the Inertia client made this request. */
    default boolean isInertia() {
        return "true".equalsIgnoreCase(header(InertiaHeaders.INERTIA));
    }

    /** Whether the client is prefetching the page. */
    default boolean isPrefetch() {
        return "prefetch".equalsIgnoreCase(header("Purpose"));
    }
}
