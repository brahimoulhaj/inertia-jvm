package com.azayr.inertia.devtools;

import com.azayr.inertia.InertiaHeaders;
import com.azayr.inertia.InertiaReply;
import com.azayr.inertia.InertiaRequest;
import com.azayr.inertia.JsonCodec;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * In-memory recorder and Read API for the Inertia DevTools protocol.
 *
 * <p>Stores entries separately per browser tab ({@code X-Inertia-Devtools-Tab}) with bounded
 * per-tab capacity and TTL eviction. Only enable in development or for authorized developers.
 */
public final class InertiaDevTools {

    public static final String ENTRIES_PATH = "/_inertia/devtools/entries";
    private static final String DEFAULT_TAB = "_default";
    private static final String REDACTED = "[REDACTED]";

    private static final Set<String> SENSITIVE_HEADERS = Set.of(
            "authorization", "cookie", "set-cookie", "proxy-authorization",
            "x-csrf-token", "x-xsrf-token", "x-api-key");

    private static final Set<String> SENSITIVE_KEYS = Set.of(
            "password", "password_confirmation", "current_password", "new_password",
            "secret", "token", "access_token", "refresh_token", "api_key", "apikey",
            "credit_card", "card_number", "cvv", "ssn");

    private final int maxEntriesPerTab;
    private final Duration ttl;
    private final Map<String, StoredEntry> byId = new ConcurrentHashMap<>();
    private final Map<String, Deque<String>> byTab = new ConcurrentHashMap<>();

    public InertiaDevTools() {
        this(50, Duration.ofMinutes(30));
    }

    public InertiaDevTools(int maxEntriesPerTab, Duration ttl) {
        if (maxEntriesPerTab < 1) {
            throw new IllegalArgumentException("maxEntriesPerTab must be >= 1");
        }
        this.maxEntriesPerTab = maxEntriesPerTab;
        this.ttl = Objects.requireNonNull(ttl, "ttl");
    }

    /** Result of recording an entry, carrying the discovery and correlation headers to attach. */
    public record Recorded(String id, String parentOut) {
    }

    /** Checks whether the request targets the DevTools Read API (and therefore must not be recorded). */
    public boolean isReadApiRequest(InertiaRequest request) {
        String path = relativePath(request);
        return path.equals(ENTRIES_PATH) || path.startsWith(ENTRIES_PATH + "/");
    }

    /** Serves {@code GET /_inertia/devtools/entries} and {@code GET /_inertia/devtools/entries/{id}}. */
    public Optional<InertiaReply> handleReadApi(InertiaRequest request, JsonCodec json) {
        if (!"GET".equals(request.method())) {
            return Optional.empty();
        }
        String path = relativePath(request);
        if (path.equals(ENTRIES_PATH)) {
            evictExpired();
            Map<String, String> query = parseQuery(request.url());
            String component = query.get("component");
            Set<String> types = parseCsv(query.get("type"));
            Set<String> exclude = parseCsv(query.get("exclude"));
            int offset = parseInt(query.get("offset"), 0);
            int limit = parseInt(query.get("limit"), Integer.MAX_VALUE);

            List<Map<String, Object>> summaries = byId.values().stream()
                    .sorted(Comparator.comparingDouble((StoredEntry e) -> e.utime).reversed())
                    .map(e -> e.meta)
                    .filter(meta -> component == null || component.equals(meta.get("component")))
                    .filter(meta -> types.isEmpty() || types.contains(String.valueOf(meta.get("requestType"))))
                    .filter(meta -> exclude.isEmpty() || !exclude.contains(String.valueOf(meta.get("requestType"))))
                    .skip(Math.max(0, offset))
                    .limit(Math.max(0, limit))
                    .toList();

            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("Content-Type", "application/json");
            headers.put("Cache-Control", "no-store");
            return Optional.of(new InertiaReply(200, headers, json.write(summaries)));
        }
        if (path.startsWith(ENTRIES_PATH + "/")) {
            evictExpired();
            String id = URLDecoder.decode(path.substring((ENTRIES_PATH + "/").length()), StandardCharsets.UTF_8);
            StoredEntry found = byId.get(id);
            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("Content-Type", "application/json");
            headers.put("Cache-Control", "no-store");
            if (found == null) {
                return Optional.of(new InertiaReply(404, headers, json.write(Map.of("error", "Entry not found"))));
            }
            return Optional.of(new InertiaReply(200, headers, json.write(found.entry)));
        }
        return Optional.empty();
    }

    /** Records an entry for a handled request and returns the id and batch root to emit on headers. */
    public Recorded record(InertiaRequest request,
                           int status,
                           Map<String, String> responseHeaders,
                           String component,
                           Map<String, Object> pageObject,
                           Map<String, Map<String, Object>> propMeta,
                           Object resolvedProps,
                           String componentPath,
                           Double serverTimingMs) {
        String id = UUID.randomUUID().toString();
        Instant now = Instant.now();
        double utime = now.getEpochSecond() + now.getNano() / 1_000_000_000.0;

        String tabUuid = blankToNull(request.header(InertiaHeaders.DEVTOOLS_TAB));
        String batchId = blankToNull(request.header(InertiaHeaders.DEVTOOLS_PARENT));
        String visitId = blankToNull(request.header(InertiaHeaders.DEVTOOLS_VISIT));
        String parentOut = (request.isPrefetch() || batchId == null) ? id : batchId;

        boolean renderedPage = component != null;
        String requestType = deriveRequestType(request, renderedPage);
        String redirectLocation = resolveRedirectLocation(status, responseHeaders);

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("id", id);
        meta.put("tabUuid", tabUuid);
        meta.put("batchId", batchId);
        meta.put("timestamp", now.toString());
        meta.put("utime", utime);
        meta.put("method", request.method());
        meta.put("url", request.fullUrl());
        meta.put("component", component);
        meta.put("requestType", requestType);
        meta.put("status", status);
        meta.put("redirectLocation", redirectLocation);
        meta.put("serverTimingMs", serverTimingMs);
        meta.put("visitId", visitId);

        Map<String, Object> http = new LinkedHashMap<>();
        http.put("requestHeaders", redactHeaders(request.headers()));
        http.put("responseHeaders", redactHeaders(responseHeaders));
        http.put("requestBody", Map.of("status", "empty"));
        http.put("responseBody", pageObject != null
                ? Map.of("status", "present", "value", redactObject(pageObject))
                : Map.of("status", "omitted", "reason", "non-inertia-response"));

        Map<String, Object> route = new LinkedHashMap<>();
        route.put("uri", request.routeUri() == null ? "" : request.routeUri());
        route.put("name", null);
        route.put("action", request.routeAction());

        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("__meta", meta);
        entry.put("http", http);
        entry.put("props", propMeta != null ? propMeta : Map.of());
        entry.put("propValues", resolvedProps instanceof Map<?, ?> map ? redactMap(map) : Map.of());
        entry.put("route", route);
        entry.put("renderSource", null);
        entry.put("componentPath", componentPath);

        store(tabUuid == null ? DEFAULT_TAB : tabUuid, new StoredEntry(id, now, utime, meta, entry));
        return new Recorded(id, parentOut);
    }

    /** Formats the HTML discovery script appended to initial full-page HTML responses. */
    public static String discoveryScript(String id, String contextPath) {
        String baseAttr = contextPath == null || contextPath.isEmpty()
                ? ""
                : " data-inertia-devtools-base-path=\"" + escapeAttr(contextPath) + "\"";
        return "\n<script data-inertia-devtools-id" + baseAttr + " type=\"application/json\">\""
                + escapeAttr(id) + "\"</script>";
    }

    /** Derives the DevTools request type following the 8-step protocol precedence table. */
    public static String deriveRequestType(InertiaRequest request, boolean renderedPage) {
        if (request.isPrecognition()) {
            return "precognition";
        }
        if (!request.isInertia()) {
            return renderedPage ? "initial" : "http";
        }
        if (blankToNull(request.header(InertiaHeaders.DEVTOOLS_DEFERRED)) != null) {
            return "deferred";
        }
        if (blankToNull(request.header(InertiaHeaders.DEVTOOLS_POLL)) != null) {
            return "poll";
        }
        if (blankToNull(request.header(InertiaHeaders.PARTIAL_COMPONENT)) != null) {
            return "partial";
        }
        if (request.isPrefetch()) {
            return "prefetch";
        }
        return "navigate";
    }

    private void store(String tabKey, StoredEntry stored) {
        byId.put(stored.id, stored);
        Deque<String> deque = byTab.computeIfAbsent(tabKey, k -> new ArrayDeque<>());
        synchronized (deque) {
            deque.addFirst(stored.id);
            while (deque.size() > maxEntriesPerTab) {
                String evicted = deque.removeLast();
                byId.remove(evicted);
            }
        }
        evictExpired();
    }

    private void evictExpired() {
        Instant cutoff = Instant.now().minus(ttl);
        byId.entrySet().removeIf(e -> e.getValue().recordedAt.isBefore(cutoff));
    }

    private static String resolveRedirectLocation(int status, Map<String, String> headers) {
        if (headers == null) {
            return null;
        }
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            String key = entry.getKey().toLowerCase(Locale.ROOT);
            if (key.equals("x-inertia-location") || key.equals("x-inertia-redirect")) {
                return entry.getValue();
            }
            if (status >= 300 && status < 400 && key.equals("location")) {
                return entry.getValue();
            }
        }
        return null;
    }

    private static Map<String, String> redactHeaders(Map<String, String> raw) {
        Map<String, String> result = new LinkedHashMap<>();
        if (raw == null) {
            return result;
        }
        raw.forEach((name, value) -> {
            String lower = name.toLowerCase(Locale.ROOT);
            result.put(lower, SENSITIVE_HEADERS.contains(lower) ? REDACTED : value);
        });
        return result;
    }

    private static Map<String, Object> redactMap(Map<?, ?> map) {
        Map<String, Object> result = new LinkedHashMap<>();
        map.forEach((rawKey, value) -> {
            String key = String.valueOf(rawKey);
            if (SENSITIVE_KEYS.contains(key.toLowerCase(Locale.ROOT))) {
                result.put(key, REDACTED);
            } else {
                result.put(key, redactObject(value));
            }
        });
        return result;
    }

    private static Object redactObject(Object value) {
        if (value instanceof Map<?, ?> map) {
            return redactMap(map);
        }
        if (value instanceof List<?> list) {
            List<Object> copy = new ArrayList<>(list.size());
            for (Object item : list) {
                copy.add(redactObject(item));
            }
            return copy;
        }
        return value;
    }

    private static String relativePath(InertiaRequest request) {
        String url = request.url();
        int query = url.indexOf('?');
        String path = query < 0 ? url : url.substring(0, query);
        String ctx = request.contextPath();
        return !ctx.isEmpty() && path.startsWith(ctx) ? path.substring(ctx.length()) : path;
    }

    private static Map<String, String> parseQuery(String url) {
        int q = url.indexOf('?');
        if (q < 0 || q == url.length() - 1) {
            return Map.of();
        }
        Map<String, String> params = new LinkedHashMap<>();
        for (String pair : url.substring(q + 1).split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                String k = URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8);
                String v = URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
                params.put(k, v);
            }
        }
        return params;
    }

    private static Set<String> parseCsv(String raw) {
        if (raw == null || raw.isBlank()) {
            return Set.of();
        }
        return Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toSet());
    }

    private static int parseInt(String raw, int fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private static String escapeAttr(String value) {
        return value.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private record StoredEntry(String id, Instant recordedAt, double utime,
                               Map<String, Object> meta, Map<String, Object> entry) {
    }
}
