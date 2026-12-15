package com.azayr.inertia.spring.test;

import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Assertions about a page object. Paths use dots, with numbers for array items: {@code users.0.name}. */
public final class InertiaPageAssert {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final Pattern SCRIPT = Pattern.compile("<script data-page=\"app\"[^>]*>(.*?)</script>", Pattern.DOTALL);

    private final JsonNode page;

    private InertiaPageAssert(JsonNode page) {
        this.page = page;
    }

    static InertiaPageAssert parse(MockHttpServletResponse response) throws UnsupportedEncodingException {
        String body = response.getContentAsString(StandardCharsets.UTF_8);
        if (!"true".equals(response.getHeader("X-Inertia"))) {
            Matcher script = SCRIPT.matcher(body);
            if (!script.find()) {
                throw new AssertionError("Not an Inertia page: HTTP " + response.getStatus() + " " + body);
            }
            body = script.group(1);
        }
        return new InertiaPageAssert(MAPPER.readTree(body));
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

    /** The whole page object, for anything this class does not cover. */
    public JsonNode json() {
        return page;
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
