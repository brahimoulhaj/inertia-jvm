package com.azayr.inertia.spring.test;

import com.azayr.inertia.InertiaHeaders;
import jakarta.servlet.http.HttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.UnsupportedEncodingException;
import java.util.Map;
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

    private static final String FLASH_SESSION_KEY = "inertia.flash";
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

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

    /**
     * Parses a page response with a reference to {@link MockMvc}, enabling
     * {@link InertiaPageAssert#reload}, {@link InertiaPageAssert#reloadOnly}, and
     * {@link InertiaPageAssert#loadDeferredProps}.
     */
    public static InertiaPageAssert page(MockMvc mvc, MvcResult result) throws UnsupportedEncodingException {
        return InertiaPageAssert.parse(mvc, result);
    }

    /**
     * Checks a flash value on a redirect (from the HTTP session) or on a rendered page.
     *
     * <pre>{@code
     * mvc.perform(post("/users").with(inertia()))
     *    .andExpect(status().isFound())
     *    .andExpect(flash("message", "User created"));
     * }</pre>
     */
    public static ResultMatcher flash(String key, Object expected) {
        return result -> {
            int status = result.getResponse().getStatus();
            if (status >= 300 && status < 400) {
                HttpSession session = result.getRequest().getSession(false);
                Object stored = session == null ? null : session.getAttribute(FLASH_SESSION_KEY);
                if (!(stored instanceof Map<?, ?> map) || !map.containsKey(key)) {
                    throw new AssertionError("Expected redirect flash '" + key + "' to be " + expected
                            + " but flash was " + stored);
                }
                JsonNode actual = MAPPER.readTree(MAPPER.writeValueAsString(map.get(key)));
                JsonNode wanted = MAPPER.readTree(MAPPER.writeValueAsString(expected));
                if (!wanted.equals(actual)) {
                    throw new AssertionError("Expected redirect flash '" + key + "' to be " + wanted
                            + " but was " + actual);
                }
                return;
            }
            InertiaPageAssert.parse(result.getResponse()).flash(key, expected);
        };
    }

    /** Checks that no flash data was stored in the session (on a redirect) or page. */
    public static ResultMatcher noFlash() {
        return result -> {
            int status = result.getResponse().getStatus();
            if (status >= 300 && status < 400) {
                HttpSession session = result.getRequest().getSession(false);
                Object stored = session == null ? null : session.getAttribute(FLASH_SESSION_KEY);
                if (stored instanceof Map<?, ?> map && !map.isEmpty()) {
                    throw new AssertionError("Unexpected redirect flash data: " + map);
                }
                return;
            }
            JsonNode flash = InertiaPageAssert.parse(result.getResponse()).json().path("flash");
            if (!flash.isMissingNode() && !flash.isEmpty()) {
                throw new AssertionError("Unexpected flash data: " + flash);
            }
        };
    }
}
