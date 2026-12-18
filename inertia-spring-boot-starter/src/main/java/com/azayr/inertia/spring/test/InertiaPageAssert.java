package com.azayr.inertia.spring.test;

import com.azayr.inertia.InertiaHeaders;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpSession;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Assertions about a page object. Paths use dots, with numbers for array items: {@code users.0.name}. */
public final class InertiaPageAssert {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final Pattern SCRIPT = Pattern.compile("<script data-page=\"[^\"]+\"[^>]*>(.*?)</script>", Pattern.DOTALL);

    @FunctionalInterface
    interface Reloader {
        InertiaPageAssert reload(List<String> only, List<String> except);
    }

    private final JsonNode page;
    private final Reloader reloader;

    private InertiaPageAssert(JsonNode page, Reloader reloader) {
        this.page = page;
        this.reloader = reloader;
    }

    static InertiaPageAssert parse(MockHttpServletResponse response) throws UnsupportedEncodingException {
        return new InertiaPageAssert(readPage(response), null);
    }

    static InertiaPageAssert parse(MockMvc mvc, MvcResult result) throws UnsupportedEncodingException {
        JsonNode page = readPage(result.getResponse());
        return new InertiaPageAssert(page, (only, except) -> performReload(mvc, result, page, only, except));
    }

    private static JsonNode readPage(MockHttpServletResponse response) throws UnsupportedEncodingException {
        String body = response.getContentAsString(StandardCharsets.UTF_8);
        if (!"true".equals(response.getHeader(InertiaHeaders.INERTIA))) {
            Matcher script = SCRIPT.matcher(body);
            if (!script.find()) {
                throw new AssertionError("Not an Inertia page: HTTP " + response.getStatus() + " " + body);
            }
            body = script.group(1);
        }
        return MAPPER.readTree(body);
    }

    private static InertiaPageAssert performReload(MockMvc mvc, MvcResult origin, JsonNode page,
                                                   List<String> only, List<String> except) {
        String url = page.path("url").asString();
        String component = page.path("component").asString();
        String version = page.path("version").asString("");
        MockHttpServletRequestBuilder request = MockMvcRequestBuilders.get(url)
                .header(InertiaHeaders.INERTIA, "true")
                .header(InertiaHeaders.VERSION, version)
                .header("X-Requested-With", "XMLHttpRequest");
        if (only != null && !only.isEmpty()) {
            request.header(InertiaHeaders.PARTIAL_COMPONENT, component);
            request.header(InertiaHeaders.PARTIAL_DATA, String.join(",", only));
        }
        if (except != null && !except.isEmpty()) {
            request.header(InertiaHeaders.PARTIAL_COMPONENT, component);
            request.header(InertiaHeaders.PARTIAL_EXCEPT, String.join(",", except));
        }
        HttpSession session = origin.getRequest().getSession(false);
        if (session instanceof MockHttpSession mockSession) {
            request.session(mockSession);
        }
        Cookie[] cookies = origin.getRequest().getCookies();
        if (cookies != null && cookies.length > 0) {
            request.cookie(cookies);
        }
        try {
            return parse(mvc, mvc.perform(request).andReturn());
        } catch (Exception e) {
            throw new AssertionError("Failed to reload Inertia page " + url, e);
        }
    }

    public InertiaPageAssert component(String expected) {
        return equal("component", page.path("component"), expected);
    }

    public InertiaPageAssert url(String expected) {
        return equal("url", page.path("url"), expected);
    }

    /** Checks a prop. The expected value is compared by its JSON representation. */
    public InertiaPageAssert prop(String path, Object expected) {
        return equal("prop '" + path + "'", find(path), expected);
    }

    public InertiaPageAssert hasProp(String path) {
        check(!find(path).isMissingNode(), "Expected prop '" + path + "' in " + page.path("props"));
        return this;
    }

    public InertiaPageAssert missingProp(String path) {
        check(find(path).isMissingNode(), "Unexpected prop '" + path + "': " + find(path));
        return this;
    }

    /** Checks the number of items of an array or object prop. */
    public InertiaPageAssert count(String path, int expected) {
        return equal("size of prop '" + path + "'", MAPPER.valueToTree(find(path).size()), expected);
    }

    public InertiaPageAssert error(String field, String message) {
        return equal("error '" + field + "'", page.path("props").path("errors").path(field), message);
    }

    public InertiaPageAssert noErrors() {
        JsonNode errors = page.path("props").path("errors");
        check(errors.isEmpty(), "Unexpected errors: " + errors);
        return this;
    }

    public InertiaPageAssert flash(String key, Object expected) {
        return equal("flash '" + key + "'", page.path("flash").path(key), expected);
    }

    /** Checks that exactly these props are deferred in the group. */
    public InertiaPageAssert deferred(String group, String... props) {
        Set<String> actual = new TreeSet<>();
        page.path("deferredProps").path(group).forEach(prop -> actual.add(prop.asString()));
        check(actual.equals(new TreeSet<>(Set.of(props))), "Deferred props of group '" + group + "' are " + actual);
        return this;
    }

    /** Reloads the current page via MockMvc and runs assertions on the reloaded page. */
    public InertiaPageAssert reload(Consumer<InertiaPageAssert> assertions) {
        assertions.accept(requireReloader().reload(List.of(), List.of()));
        return this;
    }

    /** Partially reloads only the given props and runs assertions on the response. */
    public InertiaPageAssert reloadOnly(List<String> props, Consumer<InertiaPageAssert> assertions) {
        check(!props.isEmpty(), "Specify at least one prop to reload");
        assertions.accept(requireReloader().reload(props, List.of()));
        return this;
    }

    /** Partially reloads all props except the given ones and runs assertions on the response. */
    public InertiaPageAssert reloadExcept(List<String> props, Consumer<InertiaPageAssert> assertions) {
        check(!props.isEmpty(), "Specify at least one prop to exclude");
        assertions.accept(requireReloader().reload(List.of(), props));
        return this;
    }

    /** Loads all deferred props declared on the page and runs assertions on the response. */
    public InertiaPageAssert loadDeferredProps(Consumer<InertiaPageAssert> assertions) {
        JsonNode groups = page.path("deferredProps");
        List<String> props = new ArrayList<>();
        groups.values().forEach(group -> group.forEach(prop -> props.add(prop.asString())));
        check(!props.isEmpty(), "Page has no deferred props to load");
        assertions.accept(requireReloader().reload(props, List.of()));
        return this;
    }

    /** Loads the deferred props of a specific group and runs assertions on the response. */
    public InertiaPageAssert loadDeferredProps(String group, Consumer<InertiaPageAssert> assertions) {
        JsonNode groupNode = page.path("deferredProps").path(group);
        List<String> props = new ArrayList<>();
        groupNode.forEach(prop -> props.add(prop.asString()));
        check(!props.isEmpty(), "Deferred group '" + group + "' has no props to load");
        assertions.accept(requireReloader().reload(props, List.of()));
        return this;
    }

    /** The whole page object, for anything this class does not cover. */
    public JsonNode json() {
        return page;
    }

    private Reloader requireReloader() {
        if (reloader == null) {
            throw new IllegalStateException(
                    "Reloading requires MockMvc; create the assertion with InertiaMockMvc.page(mvc, result)");
        }
        return reloader;
    }

    private JsonNode find(String path) {
        JsonNode node = page.path("props");
        for (String segment : path.split("\\.")) {
            node = node.isArray() && segment.matches("\\d+") ? node.path(Integer.parseInt(segment)) : node.path(segment);
        }
        return node;
    }

    private InertiaPageAssert equal(String what, JsonNode actual, Object expected) {
        // Through text, so that 1 and 1L are equal
        JsonNode wanted = MAPPER.readTree(MAPPER.writeValueAsString(expected));
        check(wanted.equals(actual), "Expected " + what + " to be " + wanted + " but was "
                + (actual.isMissingNode() ? "missing" : actual));
        return this;
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
