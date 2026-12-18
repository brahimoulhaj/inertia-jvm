package com.azayr.inertia.servlet.test;

import com.azayr.inertia.InertiaHeaders;
import com.azayr.inertia.JsonCodec;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Testing helpers for plain Jakarta Servlet applications using {@link HttpClient}.
 *
 * <pre>{@code
 * HttpResponse<String> response = http.send(
 *         InertiaServletTest.inertia(HttpRequest.newBuilder(uri), "v1").GET().build(),
 *         HttpResponse.BodyHandlers.ofString());
 * InertiaServletTest.page(http, response, json)
 *         .component("Users/Index")
 *         .prop("users.0.name", "Ada")
 *         .loadDeferredProps(deferred -> deferred.hasProp("stats"));
 * }</pre>
 */
public final class InertiaServletTest {

    private static final Pattern SCRIPT = Pattern.compile("<script data-page=\"[^\"]+\"[^>]*>(.*?)</script>", Pattern.DOTALL);

    private InertiaServletTest() {
    }

    /** Adds Inertia visit headers to the request builder (for an app without an asset version). */
    public static HttpRequest.Builder inertia(HttpRequest.Builder request) {
        return inertia(request, "");
    }

    /** Adds Inertia visit headers with the given asset version. */
    public static HttpRequest.Builder inertia(HttpRequest.Builder request, String version) {
        return request
                .header(InertiaHeaders.INERTIA, "true")
                .header(InertiaHeaders.VERSION, version)
                .header("X-Requested-With", "XMLHttpRequest");
    }

    /** Adds partial reload headers for the given component and props. */
    public static HttpRequest.Builder partialReload(HttpRequest.Builder request, String component, String... props) {
        return inertia(request)
                .header(InertiaHeaders.PARTIAL_COMPONENT, component)
                .header(InertiaHeaders.PARTIAL_DATA, String.join(",", props));
    }

    /** Adds Precognition live-validation headers, optionally limited to specific fields. */
    public static HttpRequest.Builder precognition(HttpRequest.Builder request, String... fields) {
        request.header(InertiaHeaders.PRECOGNITION, "true")
                .header("Accept", "application/json");
        if (fields.length > 0) {
            request.header(InertiaHeaders.PRECOGNITION_VALIDATE_ONLY, String.join(",", fields));
        }
        return request;
    }

    /** Parses an HTML or JSON Inertia response for assertions. */
    public static PageAssert page(HttpResponse<String> response, JsonCodec json) {
        return new PageAssert(parsePage(response, json), json, null);
    }

    /** Parses an Inertia response with an {@link HttpClient} to enable reload and deferred-prop helpers. */
    public static PageAssert page(HttpClient client, HttpResponse<String> response, JsonCodec json) {
        Map<String, Object> page = parsePage(response, json);
        return new PageAssert(page, json, (only, except) -> performReload(client, response, page, json, only, except));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> parsePage(HttpResponse<String> response, JsonCodec json) {
        String body = response.body();
        boolean isInertia = "true".equalsIgnoreCase(response.headers().firstValue(InertiaHeaders.INERTIA).orElse(""));
        if (!isInertia) {
            Matcher script = SCRIPT.matcher(body);
            if (!script.find()) {
                throw new AssertionError("Not an Inertia page: HTTP " + response.statusCode() + " " + body);
            }
            body = script.group(1);
        }
        Object parsed = json.read(body);
        if (!(parsed instanceof Map<?, ?> map)) {
            throw new AssertionError("Expected JSON object page, got: " + body);
        }
        return (Map<String, Object>) map;
    }

    private static PageAssert performReload(HttpClient client, HttpResponse<String> origin,
                                            Map<String, Object> page, JsonCodec json,
                                            List<String> only, List<String> except) {
        String url = String.valueOf(page.get("url"));
        String component = String.valueOf(page.get("component"));
        String version = page.get("version") == null ? "" : String.valueOf(page.get("version"));
        URI target = origin.uri().resolve(url);
        HttpRequest.Builder request = inertia(HttpRequest.newBuilder(target).GET(), version);
        if (only != null && !only.isEmpty()) {
            request.header(InertiaHeaders.PARTIAL_COMPONENT, component);
            request.header(InertiaHeaders.PARTIAL_DATA, String.join(",", only));
        }
        if (except != null && !except.isEmpty()) {
            request.header(InertiaHeaders.PARTIAL_COMPONENT, component);
            request.header(InertiaHeaders.PARTIAL_EXCEPT, String.join(",", except));
        }
        try {
            HttpResponse<String> response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
            return page(client, response, json);
        } catch (Exception e) {
            throw new AssertionError("Failed to reload Inertia page " + target, e);
        }
    }

    /** Assertions about a parsed Inertia page object. */
    public static final class PageAssert {

        @FunctionalInterface
        interface Reloader {
            PageAssert reload(List<String> only, List<String> except);
        }

        private static final Object MISSING = new Object();

        private final Map<String, Object> page;
        private final JsonCodec json;
        private final Reloader reloader;

        private PageAssert(Map<String, Object> page, JsonCodec json, Reloader reloader) {
            this.page = page;
            this.json = json;
            this.reloader = reloader;
        }

        public PageAssert component(String expected) {
            return equal("component", page.getOrDefault("component", MISSING), expected);
        }

        public PageAssert url(String expected) {
            return equal("url", page.getOrDefault("url", MISSING), expected);
        }

        public PageAssert prop(String path, Object expected) {
            return equal("prop '" + path + "'", find(path), expected);
        }

        public PageAssert hasProp(String path) {
            check(find(path) != MISSING, "Expected prop '" + path + "' in " + page.get("props"));
            return this;
        }

        public PageAssert missingProp(String path) {
            Object found = find(path);
            check(found == MISSING, "Unexpected prop '" + path + "': " + found);
            return this;
        }

        public PageAssert count(String path, int expected) {
            Object found = find(path);
            int size = found instanceof Collection<?> c ? c.size()
                    : found instanceof Map<?, ?> m ? m.size() : -1;
            check(size == expected, "Expected size of prop '" + path + "' to be " + expected + " but was " + size);
            return this;
        }

        public PageAssert error(String field, String message) {
            return equal("error '" + field + "'", find("errors." + field), message);
        }

        public PageAssert noErrors() {
            Object errors = find("errors");
            check(errors instanceof Map<?, ?> map && map.isEmpty(), "Unexpected errors: " + errors);
            return this;
        }

        public PageAssert flash(String key, Object expected) {
            Object flash = page.get("flash");
            Object actual = flash instanceof Map<?, ?> map && map.containsKey(key) ? map.get(key) : MISSING;
            return equal("flash '" + key + "'", actual, expected);
        }

        public PageAssert deferred(String group, String... props) {
            Set<String> actual = new TreeSet<>();
            Object deferredProps = page.get("deferredProps");
            if (deferredProps instanceof Map<?, ?> groups && groups.get(group) instanceof Collection<?> items) {
                items.forEach(item -> actual.add(String.valueOf(item)));
            }
            check(actual.equals(new TreeSet<>(Set.of(props))), "Deferred props of group '" + group + "' are " + actual);
            return this;
        }

        public PageAssert reload(Consumer<PageAssert> assertions) {
            assertions.accept(requireReloader().reload(List.of(), List.of()));
            return this;
        }

        public PageAssert reloadOnly(List<String> props, Consumer<PageAssert> assertions) {
            check(!props.isEmpty(), "Specify at least one prop to reload");
            assertions.accept(requireReloader().reload(props, List.of()));
            return this;
        }

        public PageAssert reloadExcept(List<String> props, Consumer<PageAssert> assertions) {
            check(!props.isEmpty(), "Specify at least one prop to exclude");
            assertions.accept(requireReloader().reload(List.of(), props));
            return this;
        }

        public PageAssert loadDeferredProps(Consumer<PageAssert> assertions) {
            List<String> props = new ArrayList<>();
            Object deferredProps = page.get("deferredProps");
            if (deferredProps instanceof Map<?, ?> groups) {
                groups.values().forEach(group -> {
                    if (group instanceof Collection<?> items) {
                        items.forEach(item -> props.add(String.valueOf(item)));
                    }
                });
            }
            check(!props.isEmpty(), "Page has no deferred props to load");
            assertions.accept(requireReloader().reload(props, List.of()));
            return this;
        }

        public PageAssert loadDeferredProps(String group, Consumer<PageAssert> assertions) {
            List<String> props = new ArrayList<>();
            Object deferredProps = page.get("deferredProps");
            if (deferredProps instanceof Map<?, ?> groups && groups.get(group) instanceof Collection<?> items) {
                items.forEach(item -> props.add(String.valueOf(item)));
            }
            check(!props.isEmpty(), "Deferred group '" + group + "' has no props to load");
            assertions.accept(requireReloader().reload(props, List.of()));
            return this;
        }

        /** The parsed page map, for anything this class does not cover. */
        public Map<String, Object> map() {
            return page;
        }

        private Reloader requireReloader() {
            if (reloader == null) {
                throw new IllegalStateException(
                        "Reloading requires HttpClient; create the assertion with InertiaServletTest.page(client, response, json)");
            }
            return reloader;
        }

        private Object find(String path) {
            Object current = page.get("props");
            for (String segment : path.split("\\.")) {
                if (current instanceof Map<?, ?> map && map.containsKey(segment)) {
                    current = map.get(segment);
                } else if (current instanceof List<?> list && segment.matches("\\d+")) {
                    int index = Integer.parseInt(segment);
                    if (index >= 0 && index < list.size()) {
                        current = list.get(index);
                    } else {
                        return MISSING;
                    }
                } else {
                    return MISSING;
                }
            }
            return current;
        }

        private PageAssert equal(String what, Object actual, Object expected) {
            if (actual == MISSING) {
                throw new AssertionError("Expected " + what + " to be " + expected + " but was missing");
            }
            Object actualTree = json.read(json.write(actual));
            Object expectedTree = json.read(json.write(expected));
            check(Objects.equals(expectedTree, actualTree),
                    "Expected " + what + " to be " + expectedTree + " but was " + actualTree);
            return this;
        }

        private static void check(boolean condition, String message) {
            if (!condition) {
                throw new AssertionError(message);
            }
        }
    }
}
