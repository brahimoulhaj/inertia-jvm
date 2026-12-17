package com.azayr.inertia.spring.test;

import com.azayr.inertia.InertiaHeaders;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.function.Consumer;

/**
 * MockMvc support:
 *
 * <pre>{@code
 * mvc.perform(get("/users").with(inertia()))
 *    .andExpect(page(page -> page.component("Users/Index").prop("users.0.name", "Ada")));
 * }</pre>
 */
public final class InertiaMockMvc {

    private InertiaMockMvc() {
    }

    /** Makes the request an Inertia visit, for an application without built assets. */
    public static RequestPostProcessor inertia() {
        return inertia("");
    }

    /** Makes the request an Inertia visit from a client with the given asset version. */
    public static RequestPostProcessor inertia(String version) {
        return request -> {
            request.addHeader(InertiaHeaders.INERTIA, "true");
            request.addHeader(InertiaHeaders.VERSION, version);
            request.addHeader("X-Requested-With", "XMLHttpRequest");
            return request;
        };
    }

    /** Makes the request a partial reload of the given props. */
    public static RequestPostProcessor partialReload(String component, String... props) {
        return request -> {
            request.addHeader(InertiaHeaders.PARTIAL_COMPONENT, component);
            request.addHeader(InertiaHeaders.PARTIAL_DATA, String.join(",", props));
            return inertia().postProcessRequest(request);
        };
    }

    /** Makes the request a Precognition live-validation request, optionally limited to specific fields. */
    public static RequestPostProcessor precognition(String... fields) {
        return request -> {
            request.addHeader(InertiaHeaders.PRECOGNITION, "true");
            request.addHeader("Accept", "application/json");
            if (fields.length > 0) {
                request.addHeader(InertiaHeaders.PRECOGNITION_VALIDATE_ONLY, String.join(",", fields));
            }
            return request;
        };
    }

    /** Checks the page object of an HTML or JSON response. */
    public static ResultMatcher page(Consumer<InertiaPageAssert> assertions) {
        return result -> assertions.accept(InertiaPageAssert.parse(result.getResponse()));
    }
}
