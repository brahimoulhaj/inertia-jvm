package com.azayr.inertia;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Decides which props a request gets, evaluates those and no others, and collects the page
 * object's prop metadata.
 */
final class PropsResolver {

    private static final Logger log = LoggerFactory.getLogger(PropsResolver.class);

    private final boolean partial;
    private final boolean prepending;
    private final boolean exposeSharedPropKeys;
    private final List<String> only;
    private final List<String> except;
    private final List<String> reset;
    private final List<String> loadedOnce;

    private final Set<String> sharedKeys = new LinkedHashSet<>();
    private final Map<String, List<String>> deferred = new LinkedHashMap<>();
    private final List<String> rescued = new ArrayList<>();
    private final List<String> merge = new ArrayList<>();
    private final List<String> prepend = new ArrayList<>();
    private final List<String> deepMerge = new ArrayList<>();
    private final List<String> matchOn = new ArrayList<>();
    private final Map<String, Object> scroll = new LinkedHashMap<>();
    private final Map<String, Object> once = new LinkedHashMap<>();
    private final Map<String, Object> live = new LinkedHashMap<>();
    private final Map<String, Map<String, Object>> devtoolsProps = new LinkedHashMap<>();

    PropsResolver(InertiaRequest request, String component) {
        this(request, component, true);
    }

    PropsResolver(InertiaRequest request, String component, boolean exposeSharedPropKeys) {
        this.partial = component.equals(request.header(InertiaHeaders.PARTIAL_COMPONENT));
        this.prepending = "prepend".equals(request.header(InertiaHeaders.INFINITE_SCROLL_MERGE_INTENT));
        this.exposeSharedPropKeys = exposeSharedPropKeys;
        this.only = list(request, InertiaHeaders.PARTIAL_DATA);
        this.except = list(request, InertiaHeaders.PARTIAL_EXCEPT);
        this.reset = list(request, InertiaHeaders.RESET);
        this.loadedOnce = list(request, InertiaHeaders.EXCEPT_ONCE_PROPS);
    }

    Map<String, Object> resolve(Map<String, Object> shared, Map<String, Object> page) {
        for (String key : shared.keySet()) {
            int dot = key.indexOf('.');
            sharedKeys.add(dot < 0 ? key : key.substring(0, dot));
        }
        Map<String, Object> all = new LinkedHashMap<>(shared);
        all.putAll(page);
        return resolveAll(unpackDottedKeys(all), "", false);
    }

    /** Page object fields describing the resolved props; empty ones are left out. */
    Map<String, Object> metadata() {
        Map<String, Object> result = new LinkedHashMap<>();
        if (exposeSharedPropKeys) {
            putIfAny(result, "sharedProps", sharedKeys);
        }
        putIfAny(result, "mergeProps", merge);
        putIfAny(result, "prependProps", prepend);
        putIfAny(result, "deepMergeProps", deepMerge);
        putIfAny(result, "matchPropsOn", matchOn);
        putIfAny(result, "deferredProps", deferred);
        putIfAny(result, "rescuedProps", rescued);
        putIfAny(result, "scrollProps", scroll);
        putIfAny(result, "onceProps", once);
        putIfAny(result, "liveProps", live);
        return result;
    }

    /** Per-prop metadata for Inertia DevTools, keyed by dotted path. */
    Map<String, Map<String, Object>> devtoolsProps() {
        return devtoolsProps;
    }

    private Map<String, Object> resolveAll(Map<String, Object> props, String prefix, boolean parentResolved) {
        Map<String, Object> result = new LinkedHashMap<>();
        props.forEach((key, original) -> {
            String path = prefix.isEmpty() ? key : prefix + "." + key;
            Object prop = original;

            // Filter before evaluating, so props that are not sent never run their queries.
            if (partial && !bypassesFilters(prop, parentResolved) && !matchesPartialRequest(path)) {
                return;
            }
            if (!partial && excludedFromFullVisit(prop, path)) {
                recordDevToolsProp(path, prop, false);
                return;
            }

            Object value = evaluate(prop, path, parentResolved);
            // A supplier may return a Prop, which then takes part in filtering and metadata itself.
            if (value != prop && value instanceof Prop<?>) {
                prop = value;
                if (!partial && excludedFromFullVisit(prop, path)) {
                    recordDevToolsProp(path, prop, false);
                    return;
                }
                value = evaluate(prop, path, parentResolved);
            }
            if (value == RESCUED) {
                recordDevToolsProp(path, prop, true);
                return;
            }

            Map<String, Object> nested = asProps(value);
            if (nested == null) {
                if (prefix.isEmpty() || prop instanceof Prop<?>) {
                    recordDevToolsProp(path, prop, false);
                }
                result.put(key, value);
            } else {
                if (prefix.isEmpty() && prop instanceof Prop<?>) {
                    recordDevToolsProp(path, prop, false);
                }
                result.put(key, resolveAll(nested, path, parentResolved || !(prop instanceof Map)));
                if (prefix.isEmpty() && !(prop instanceof Prop<?>) && !hasChildDevToolsProp(path)) {
                    recordDevToolsProp(path, prop, false);
                }
            }
        });
        return result;
    }

    private static final Object RESCUED = new Object();

    private boolean hasChildDevToolsProp(String prefix) {
        String dot = prefix + ".";
        for (String key : devtoolsProps.keySet()) {
            if (key.startsWith(dot)) {
                return true;
            }
        }
        return false;
    }

    private void recordDevToolsProp(String path, Object prop, boolean wasRescued) {
        Map<String, Object> meta = new LinkedHashMap<>();
        String top = path.indexOf('.') < 0 ? path : path.substring(0, path.indexOf('.'));
        meta.put("shared", sharedKeys.contains(top));
        if (prop instanceof Prop<?> p) {
            String type = p.always ? "always"
                    : p.deferGroup != null ? "defer"
                    : p.optional ? "optional"
                    : p.scrollMetadata != null ? "scroll"
                    : p.merge ? "merge"
                    : p.once ? "once"
                    : null;
            if (type != null) {
                meta.put("inertiaType", type);
            }
            if (p.deferGroup != null) {
                meta.put("deferGroup", p.deferGroup);
            }
            if (reset.contains(path)) {
                meta.put("reset", true);
            }
            if (p.once) {
                meta.put("once", true);
            }
            if (!p.listeners.isEmpty()) {
                meta.put("live", true);
            }
            if (p.merge || p.scrollMetadata != null) {
                meta.put("mergeDirection", (p.prepend || prepending) ? "prepend" : "append");
            }
            if (p.deepMerge) {
                meta.put("deepMerge", true);
            }
            if (wasRescued) {
                meta.put("rescued", true);
            }
        }
        devtoolsProps.put(path, meta);
    }

    private Object evaluate(Object prop, String path, boolean parentResolved) {
        if (prop instanceof Prop<?> p) {
            return evaluateProp(p, path, parentResolved);
        }
        return prop instanceof Supplier<?> s ? s.get() : prop;
    }

    private <T> Object evaluateProp(Prop<T> declared, String path, boolean parentResolved) {
        Prop<T> prop = declared.withMergeIntent(prepending);
        T value;
        Map<String, Object> scrollState = null;
        try {
            value = prop.supplier.get();
            if (prop.scrollMetadata != null) {
                scrollState = prop.scrollState(value, reset.contains(path));
            }
        } catch (RuntimeException e) {
            if (!prop.rescue) {
                throw e;
            }
            log.error("Deferred Inertia prop '{}' failed and was rescued", path, e);
            rescued.add(path);
            return RESCUED;
        }

        collectMerge(prop, path);
        if (scrollState != null) {
            scroll.put(path, scrollState);
        }
        collectOnce(prop, path);
        collectLive(prop, path, parentResolved);

        return value instanceof ScrollPage<?> page ? Map.of("data", page.items()) : value;
    }

    private static boolean bypassesFilters(Object prop, boolean parentResolved) {
        return parentResolved || prop instanceof Prop<?> p && p.always;
    }

    private boolean excludedFromFullVisit(Object candidate, String path) {
        if (!(candidate instanceof Prop<?> declared)) {
            return false;
        }
        Prop<?> prop = declared.withMergeIntent(prepending);
        boolean alreadyLoaded = prop.once && !prop.fresh && loadedOnce.contains(onceKey(prop, path));

        if (prop.optional || prop.deferGroup != null) {
            if (prop.deferGroup != null && !alreadyLoaded) {
                deferred.computeIfAbsent(prop.deferGroup, k -> new ArrayList<>()).add(path);
            }
            collectMerge(prop, path);
            collectOnce(prop, path);
            collectLive(prop, path, false);
            return true;
        }
        if (alreadyLoaded) {
            collectOnce(prop, path);
            collectLive(prop, path, false);
            return true;
        }
        return false;
    }

    private void collectMerge(Prop<?> prop, String path) {
        if (!prop.merge || reset.contains(path) || !selected(path)) {
            return;
        }
        if (prop.deepMerge) {
            deepMerge.add(path);
        } else if (prop.appendPaths.isEmpty() && prop.prependPaths.isEmpty()) {
            (prop.prepend ? prepend : merge).add(path);
        } else {
            prop.appendPaths.forEach(p -> merge.add(path + "." + p));
            prop.prependPaths.forEach(p -> prepend.add(path + "." + p));
        }
        prop.matchOn.forEach(field -> matchOn.add(path + "." + field));
    }

    private void collectOnce(Prop<?> prop, String path) {
        if (!prop.once || !selected(path)) {
            return;
        }
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("prop", path);
        entry.put("expiresAt", prop.onceExpiry == null ? null : prop.onceExpiry.get().toEpochMilli());
        once.put(onceKey(prop, path), entry);
    }

    private void collectLive(Prop<?> prop, String path, boolean parentResolved) {
        if (prop.listeners.isEmpty() || !bypassesFilters(prop, parentResolved) && !selected(path)) {
            return;
        }
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("listeners", prop.listeners.stream().map(listener -> Map.of(
                "channel", Map.of("name", listener.channel(),
                        "type", listener.type().protocolName),
                "events", listener.events())).toList());
        if (prop.throttle != null) {
            entry.put("throttle", prop.throttle.toMillis());
        }
        live.put(path, entry);
    }

    private static String onceKey(Prop<?> prop, String path) {
        return prop.onceKey != null ? prop.onceKey : path;
    }

    /** Whether a prop, one of its ancestors or one of its descendants was asked for. */
    private boolean matchesPartialRequest(String path) {
        return selected(path)
                || !only.isEmpty()
                && only.stream().anyMatch(o -> o.startsWith(path + "."))
                && !within(path, except);
    }

    /** Whether a partial reload names this prop or an ancestor. Always true on full visits. */
    private boolean selected(String path) {
        return !partial || (only.isEmpty() || within(path, only)) && !within(path, except);
    }

    private static boolean within(String path, List<String> parents) {
        return parents.stream().anyMatch(parent -> path.equals(parent) || path.startsWith(parent + "."));
    }

    /** Turns {@code {"auth.user": x}} into {@code {"auth": {"user": x}}}. */
    private static Map<String, Object> unpackDottedKeys(Map<String, Object> props) {
        if (props.keySet().stream().noneMatch(key -> key.contains("."))) {
            return props;
        }
        Map<String, Object> result = new LinkedHashMap<>();
        props.forEach((key, value) -> {
            if (!key.contains(".")) {
                result.put(key, value);
            }
        });
        props.forEach((key, value) -> {
            if (!key.contains(".")) {
                return;
            }
            String[] segments = key.split("\\.");
            Map<String, Object> target = result;
            for (int i = 0; i < segments.length - 1; i++) {
                Object current = target.get(segments[i]);
                if (current instanceof Supplier<?> supplier) {
                    current = supplier.get();
                }
                Map<String, Object> existing = asProps(current);
                Map<String, Object> child = existing == null ? new LinkedHashMap<>() : new LinkedHashMap<>(existing);
                target.put(segments[i], child);
                target = child;
            }
            target.put(segments[segments.length - 1], value);
        });
        return result;
    }

    /** The value as nested props, or {@code null} when it is opaque data for the JSON codec. */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> asProps(Object value) {
        return value instanceof Map<?, ?> map && map.keySet().stream().allMatch(String.class::isInstance)
                ? (Map<String, Object>) map
                : null;
    }

    private static List<String> list(InertiaRequest request, String header) {
        String value = request.header(header);
        return value == null ? List.of()
                : Arrays.stream(value.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    private static void putIfAny(Map<String, Object> target, String key, Object value) {
        boolean empty = value instanceof Map<?, ?> map ? map.isEmpty() : ((java.util.Collection<?>) value).isEmpty();
        if (!empty) {
            target.put(key, value);
        }
    }
}
