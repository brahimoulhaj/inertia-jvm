package com.azayr.inertia;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * A prop with protocol behaviour. Behaviours are independent and combine freely, for example
 * {@code Inertia.defer(feed::load).merge().matchOn("id")}. Instances are immutable: every method
 * returns a modified copy, so a prop can be kept in a constant.
 *
 * <p>Create instances with the factory methods of {@link Inertia}.
 */
public final class Prop<T> implements Cloneable {

    /** Visibility of a live prop's broadcast channel. */
    public enum ChannelType {
        PUBLIC("public"),
        PRIVATE("private"),
        PRESENCE("presence"),
        /** A private channel whose messages are end-to-end encrypted. */
        ENCRYPTED("encrypted-private");

        /** Name of the type in the page object. */
        final String protocolName;

        ChannelType(String protocolName) {
            this.protocolName = protocolName;
        }
    }

    record Listener(String channel, ChannelType type, List<String> events) {
    }

    final Supplier<? extends T> supplier;

    boolean always;
    boolean optional;
    String deferGroup;
    boolean rescue;

    boolean merge;
    boolean deepMerge;
    boolean prepend;
    List<String> appendPaths = List.of();
    List<String> prependPaths = List.of();
    List<String> matchOn = List.of();

    boolean once;
    String onceKey;
    Supplier<Instant> onceExpiry;
    boolean fresh;

    String scrollWrapper;
    Function<? super T, ScrollMetadata> scrollMetadata;

    List<Listener> listeners = List.of();
    Duration throttle;

    Prop(Supplier<? extends T> supplier) {
        this.supplier = Objects.requireNonNull(supplier, "supplier");
    }

    /** Sends the prop on every response, even when a partial reload does not ask for it. */
    public Prop<T> always() {
        Prop<T> p = copy();
        p.always = true;
        return p;
    }

    /** Sends the prop only when a partial reload asks for it. */
    public Prop<T> optional() {
        Prop<T> p = copy();
        p.optional = true;
        return p;
    }

    /** Loads the prop in a follow-up request, after the page has rendered. */
    public Prop<T> defer() {
        return defer("default");
    }

    /** Like {@link #defer()}. Each group is loaded by its own request, in parallel with the others. */
    public Prop<T> defer(String group) {
        Prop<T> p = copy();
        p.deferGroup = Objects.requireNonNull(group, "group");
        return p;
    }

    /** Logs a failure of a deferred prop and lets the client render its {@code rescue} slot instead of failing. */
    public Prop<T> rescue() {
        Prop<T> p = copy();
        p.rescue = true;
        return p;
    }

    /** Appends to the client's current value on partial reloads, instead of replacing it. */
    public Prop<T> merge() {
        Prop<T> p = copy();
        p.merge = true;
        return p.checkLive();
    }

    /** Merges nested objects and arrays into the client's current value on partial reloads. */
    public Prop<T> deepMerge() {
        Prop<T> p = merge();
        p.deepMerge = true;
        return p;
    }

    /** Prepends to the client's current value on partial reloads. */
    public Prop<T> prepend() {
        Prop<T> p = merge();
        p.prepend = true;
        return p;
    }

    /** Appends only the array at this path inside the prop. */
    public Prop<T> append(String path) {
        Prop<T> p = merge();
        p.appendPaths = plus(appendPaths, path);
        return p;
    }

    /** Appends the array at this path, updating items whose {@code matchOn} field is equal. */
    public Prop<T> append(String path, String matchOn) {
        return append(path).matchOn(path + "." + matchOn);
    }

    /** Prepends only the array at this path inside the prop. */
    public Prop<T> prepend(String path) {
        Prop<T> p = merge();
        p.prependPaths = plus(prependPaths, path);
        return p;
    }

    /** Prepends the array at this path, updating items whose {@code matchOn} field is equal. */
    public Prop<T> prepend(String path, String matchOn) {
        return prepend(path).matchOn(path + "." + matchOn);
    }

    /**
     * Field that identifies items while merging, so an existing item is updated rather than
     * duplicated. Relative to the prop: {@code "id"}, or {@code "data.id"} for a nested array.
     */
    public Prop<T> matchOn(String field) {
        Prop<T> p = copy();
        p.matchOn = plus(matchOn, field);
        return p;
    }

    /** Lets the client remember the value and skip it on later pages. */
    public Prop<T> once() {
        Prop<T> p = copy();
        p.once = true;
        return p;
    }

    /** Identifies a once prop across pages that name it differently. Defaults to the prop name. */
    public Prop<T> key(String key) {
        Prop<T> p = once();
        p.onceKey = Objects.requireNonNull(key, "key");
        return p;
    }

    /** How long the client may remember a once prop. */
    public Prop<T> expiresIn(Duration ttl) {
        Objects.requireNonNull(ttl, "ttl");
        Prop<T> p = once();
        p.onceExpiry = () -> Instant.now().plus(ttl);
        return p;
    }

    /** Until when the client may remember a once prop. */
    public Prop<T> expiresAt(Instant instant) {
        Objects.requireNonNull(instant, "instant");
        Prop<T> p = once();
        p.onceExpiry = () -> instant;
        return p;
    }

    /** Sends a once prop again even though the client remembers it. */
    public Prop<T> fresh() {
        return fresh(true);
    }

    /** Sends a once prop again when the condition holds. */
    public Prop<T> fresh(boolean condition) {
        Prop<T> p = once();
        p.fresh = condition;
        return p;
    }

    /**
     * Reloads the prop when one of the events is broadcast on the channel. The application
     * broadcasts the events itself, through a server its frontend is connected to.
     *
     * @param channel channel name without a {@code private-} or {@code presence-} prefix
     */
    public Prop<T> listen(String channel, ChannelType type, String... events) {
        if (events.length == 0) {
            throw new IllegalArgumentException("A live prop needs at least one event");
        }
        Prop<T> p = copy();
        p.listeners = plus(listeners, new Listener(channel, type, List.of(events)));
        return p.checkLive();
    }

    /** Limits how often broadcast events may reload the prop. */
    public Prop<T> throttle(Duration interval) {
        Prop<T> p = copy();
        p.throttle = Objects.requireNonNull(interval, "interval");
        return p;
    }

    Prop<T> scroll(String wrapper, Function<? super T, ScrollMetadata> metadata) {
        Prop<T> p = merge();
        p.scrollWrapper = wrapper;
        p.scrollMetadata = metadata;
        return p;
    }

    /** Applies the direction the client is scrolling in. */
    Prop<T> withMergeIntent(boolean prepending) {
        if (scrollWrapper == null) {
            return this;
        }
        return prepending ? prepend(scrollWrapper) : append(scrollWrapper);
    }

    Map<String, Object> scrollState(T value, boolean reset) {
        ScrollMetadata m = scrollMetadata.apply(value);
        Map<String, Object> state = new LinkedHashMap<>();
        state.put("pageName", m.pageName());
        state.put("previousPage", m.previousPage());
        state.put("nextPage", m.nextPage());
        state.put("currentPage", m.currentPage());
        state.put("reset", reset);
        return state;
    }

    private Prop<T> checkLive() {
        if (merge && !listeners.isEmpty()) {
            throw new IllegalStateException("A prop cannot be both live and merged");
        }
        return this;
    }

    private Prop<T> copy() {
        try {
            @SuppressWarnings("unchecked")
            Prop<T> clone = (Prop<T>) super.clone();
            return clone;
        } catch (CloneNotSupportedException e) {
            throw new AssertionError(e);
        }
    }

    private static <E> List<E> plus(List<E> list, E element) {
        List<E> result = new ArrayList<>(list);
        result.add(element);
        return List.copyOf(result);
    }
}
