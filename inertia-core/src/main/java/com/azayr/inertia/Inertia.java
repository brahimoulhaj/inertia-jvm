package com.azayr.inertia;

import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Entry point for controllers.
 *
 * <pre>{@code
 * return Inertia.render("Users/Index", Map.of(
 *         "users", users.findAll(),
 *         "stats", Inertia.defer(stats::compute)));
 * }</pre>
 */
public final class Inertia {

    private Inertia() {
    }

    // ---- responses

    /** Renders a page component without props. */
    public static InertiaResponse render(String component) {
        return new InertiaResponse(component, null);
    }

    /**
     * Renders a page component.
     *
     * @param props a {@code Map}, or any object that serializes to a JSON object, such as a record.
     *              Values may be {@link Prop}s or {@link Supplier}s, which are only evaluated when sent.
     */
    public static InertiaResponse render(String component, Object props) {
        return new InertiaResponse(component, props);
    }

    /** Redirects within the app. A URL that starts with a slash is relative to the context path. */
    public static InertiaRedirect redirect(String url) {
        return new InertiaRedirect(Objects.requireNonNull(url, "url"), false);
    }

    /** Redirects to the page the request came from, or to {@code /} when unknown. */
    public static InertiaRedirect back() {
        return back("/");
    }

    /** Redirects to the page the request came from, or to the fallback when unknown. */
    public static InertiaRedirect back(String fallback) {
        return new InertiaRedirect(Objects.requireNonNull(fallback, "fallback"), true);
    }

    /** Sends the browser to a URL outside the Inertia app. */
    public static InertiaLocation location(String url) {
        return new InertiaLocation(url);
    }

    /** Answers a Precognition live-validation request as valid ({@code 204 No Content}). */
    public static InertiaPrecognition precognition() {
        return InertiaPrecognition.INSTANCE;
    }

    // ---- props

    /** A regular prop that is only evaluated when the response includes it. */
    public static <T> Prop<T> lazy(Supplier<? extends T> value) {
        return new Prop<>(value);
    }

    /** See {@link Prop#always()}. */
    public static <T> Prop<T> always(Supplier<? extends T> value) {
        return Inertia.<T>lazy(value).always();
    }

    /** See {@link Prop#optional()}. */
    public static <T> Prop<T> optional(Supplier<? extends T> value) {
        return Inertia.<T>lazy(value).optional();
    }

    /** See {@link Prop#defer()}. */
    public static <T> Prop<T> defer(Supplier<? extends T> value) {
        return Inertia.<T>lazy(value).defer();
    }

    /** See {@link Prop#defer(String)}. */
    public static <T> Prop<T> defer(Supplier<? extends T> value, String group) {
        return Inertia.<T>lazy(value).defer(group);
    }

    /** See {@link Prop#merge()}. */
    public static <T> Prop<T> merge(Supplier<? extends T> value) {
        return Inertia.<T>lazy(value).merge();
    }

    /** See {@link Prop#deepMerge()}. */
    public static <T> Prop<T> deepMerge(Supplier<? extends T> value) {
        return Inertia.<T>lazy(value).deepMerge();
    }

    /** See {@link Prop#once()}. */
    public static <T> Prop<T> once(Supplier<? extends T> value) {
        return Inertia.<T>lazy(value).once();
    }

    /** A prop for the client's {@code <InfiniteScroll>} component. */
    public static <T> Prop<ScrollPage<T>> scroll(Supplier<ScrollPage<T>> page) {
        return Inertia.<ScrollPage<T>>lazy(page).scroll("data", ScrollPage::metadata);
    }

    /**
     * An infinite scroll prop with a custom shape.
     *
     * @param wrapper  path of the array inside the value that grows while scrolling
     * @param metadata reads the pagination state from the value
     */
    public static <T> Prop<T> scroll(Supplier<? extends T> value, String wrapper,
                                     Function<? super T, ScrollMetadata> metadata) {
        return Inertia.<T>lazy(value).scroll(Objects.requireNonNull(wrapper), Objects.requireNonNull(metadata));
    }

    /** A prop that reloads on broadcast events. See {@link Prop#listen}. */
    public static <T> Prop<T> live(Supplier<? extends T> value, String channel, Prop.ChannelType type,
                                   String... events) {
        return Inertia.<T>lazy(value).listen(channel, type, events);
    }

    /** Builds a live-prop broadcast payload without an embedded event name (for event-based transports). */
    public static LiveBroadcast broadcast() {
        return new LiveBroadcast(null);
    }

    /** Builds a live-prop broadcast payload with an embedded event name (for channel-level transports). */
    public static LiveBroadcast broadcast(String event) {
        return new LiveBroadcast(Objects.requireNonNull(event, "event"));
    }
}
