package com.azayr.inertia;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Renders a page component. Create it with {@link Inertia#render}; not meant to be reused across requests. */
public final class InertiaResponse implements InertiaResult {

    final String component;
    final Object props;
    final Map<String, Object> extraProps = new LinkedHashMap<>();
    final Map<String, Object> flash = new LinkedHashMap<>();
    final Map<String, Object> viewData = new LinkedHashMap<>();
    final List<String> head = new ArrayList<>();
    String fallbackHead;
    String url;
    int status = 200;
    Boolean encryptHistory;
    Boolean preserveBigIntegers;
    boolean clearHistory;
    boolean ssr = true;

    InertiaResponse(String component, Object props) {
        this.component = Objects.requireNonNull(component, "component");
        this.props = props;
    }

    /** The page component name. */
    public String component() {
        return component;
    }

    /** Adds a prop. Unlike {@code Map.of}, the value may be {@code null}. */
    public InertiaResponse with(String key, Object value) {
        extraProps.put(key, value);
        return this;
    }

    /** Adds flash data to this page. To flash across a redirect, use {@link InertiaRedirect#flash}. */
    public InertiaResponse flash(String key, Object value) {
        flash.put(key, value);
        return this;
    }

    /** Sets a placeholder of the root template, HTML-escaped. Only used on full page loads. */
    public InertiaResponse withViewData(String key, Object value) {
        viewData.put(key, value);
        return this;
    }

    /** Sets the HTTP status, e.g. 404 for an error page. */
    public InertiaResponse status(int status) {
        this.status = status;
        return this;
    }

    /** Overrides the {@code url} field of the Inertia page object for this response. */
    public InertiaResponse url(String url) {
        this.url = Objects.requireNonNull(url, "url");
        return this;
    }

    /** Overrides the configured default for encrypting this page's history state. */
    public InertiaResponse encryptHistory(boolean encrypt) {
        this.encryptHistory = encrypt;
        return this;
    }

    /** The per-response history encryption override, or {@code null} when using the configured default. */
    public Boolean encryptHistory() {
        return encryptHistory;
    }

    /** Makes the client discard its encrypted history state, typically after logout. */
    public InertiaResponse clearHistory() {
        this.clearHistory = true;
        return this;
    }

    /** Overrides the configured default for sending unsafe integers as {@code BigInt} markers. */
    public InertiaResponse preserveBigIntegers(boolean preserve) {
        this.preserveBigIntegers = preserve;
        return this;
    }

    /** Skips server-side rendering for this page. */
    public InertiaResponse withoutSsr() {
        this.ssr = false;
        return this;
    }

    /**
     * Adds server-managed {@code <head>} tags for Inertia v3 {@code serverHead}. Sent in the
     * {@code head} prop on every visit and rendered into {@code {{ inertiaHead }}} when SSR is not used.
     */
    public InertiaResponse head(String... tags) {
        for (String tag : tags) {
            if (tag != null && !tag.isBlank()) {
                head.add(tag.trim());
            }
        }
        return this;
    }

    /** Adds an HTML-escaped {@code <title>} tag to server-managed {@code <head>} tags. */
    public InertiaResponse title(String title) {
        return head("<title>" + escapeHtml(Objects.requireNonNull(title, "title")) + "</title>");
    }

    /** Adds an HTML-escaped {@code <meta name="..." content="...">} tag to server-managed {@code <head>} tags. */
    public InertiaResponse meta(String name, String content) {
        return head("<meta name=\"" + escapeHtml(Objects.requireNonNull(name, "name"))
                + "\" content=\"" + escapeHtml(Objects.requireNonNull(content, "content")) + "\">");
    }

    /** Sets fallback {@code {{ inertiaHead }}} HTML when this page is not rendered on the server. */
    public InertiaResponse fallbackHead(String fallbackHead) {
        this.fallbackHead = Objects.requireNonNull(fallbackHead, "fallbackHead");
        return this;
    }

    private static String escapeHtml(String value) {
        return value.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;");
    }
}
