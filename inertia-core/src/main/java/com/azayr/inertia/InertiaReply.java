package com.azayr.inertia;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A complete HTTP response for a framework integration to write out.
 *
 * @param status  HTTP status code
 * @param headers response headers; {@code Vary} must be added to existing values, not replace them
 * @param body    response body, to be written as UTF-8; never {@code null}
 */
public record InertiaReply(int status, Map<String, String> headers, String body) {

    static InertiaReply of(int status, String headerName, String headerValue) {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Vary", InertiaHeaders.INERTIA);
        headers.put(headerName, headerValue);
        return new InertiaReply(status, headers, "");
    }
}
