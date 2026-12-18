package com.azayr.inertia;

import com.azayr.inertia.devtools.InertiaDevTools;
import com.azayr.inertia.ssr.SsrGateway;
import com.azayr.inertia.ssr.SsrMarkup;
import com.azayr.inertia.view.RootView;
import com.azayr.inertia.vite.AssetProvider;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * The protocol, independent of any web framework: turns a controller's {@link InertiaResult} into
 * an {@link InertiaReply}. Thread-safe.
 *
 * <p>A framework integration calls {@link #intercept} before the controller, {@link #respond} with
 * what the controller returned, and {@link #redirect} for redirects issued by other code.
 */
public final class InertiaEngine {

    private static final String FLASH = "inertia.flash";
    private static final String ERRORS = "inertia.errors";
    private static final String CLEAR_HISTORY = "inertia.clearHistory";
    private static final String PRESERVE_FRAGMENT = "inertia.preserveFragment";

    private static final Set<String> SEE_OTHER_METHODS = Set.of("PUT", "PATCH", "DELETE", "QUERY");
    private static final Pattern HAS_DATA_INERTIA = Pattern.compile("\\sdata-inertia(=|\\s|>)");
    private static final Pattern OPEN_TAG = Pattern.compile("^<([a-zA-Z][^\\s/>]*)");

    private final JsonCodec json;
    private final RootView rootView;
    private final AssetProvider assets;
    private final SsrGateway ssr;
    private final String rootId;
    private final String fallbackHead;
    private final List<InertiaSharedProps> sharedProps;
    private final Predicate<InertiaRequest> encryptHistory;
    private final boolean preserveBigIntegers;
    private final boolean allErrors;
    private final boolean exposeSharedPropKeys;
    private final Function<InertiaRequest, String> urlResolver;
    private final Predicate<String> pageExists;
    private final InertiaDevTools devtools;

    private InertiaEngine(Builder builder) {
        this.json = builder.json;
        this.rootView = builder.rootView;
        this.assets = builder.assets;
        this.ssr = builder.ssr;
        this.rootId = builder.rootId;
        this.fallbackHead = builder.fallbackHead;
        this.sharedProps = List.copyOf(builder.sharedProps);
        this.encryptHistory = builder.encryptHistory;
        this.preserveBigIntegers = builder.preserveBigIntegers;
        this.allErrors = builder.allErrors;
        this.exposeSharedPropKeys = builder.exposeSharedPropKeys;
        this.urlResolver = builder.urlResolver;
        this.pageExists = builder.buildPageExists(this.assets);
        this.devtools = builder.devtools;
    }

    /** Returns the configured DevTools recorder, or {@code null} when DevTools is disabled. */
    public InertiaDevTools devtools() {
        return devtools;
    }

    public static Builder builder(JsonCodec json, RootView rootView) {
        return new Builder(json, rootView);
    }

    /**
     * Handles DevTools Read API requests (when enabled) and checks the client's asset version.
     * When a reply is present, send it instead of running the controller.
     */
    public Optional<InertiaReply> intercept(InertiaRequest request) {
        if (devtools != null) {
            Optional<InertiaReply> readApi = devtools.handleReadApi(request, json);
            if (readApi.isPresent()) {
                return readApi;
            }
        }
        if (!request.isInertia() || !"GET".equals(request.method())) {
            return Optional.empty();
        }
        String version = assets.version();
        if (version.equals(Objects.requireNonNullElse(request.header(InertiaHeaders.VERSION), ""))) {
            return Optional.empty();
        }
        InertiaReply reply = InertiaReply.of(409, InertiaHeaders.LOCATION, request.fullUrl());
        reply.headers().put(InertiaHeaders.VERSION, version);
        return Optional.of(recordNonPage(request, reply));
    }

    public InertiaReply respond(InertiaResult result, InertiaRequest request) {
        if (result instanceof InertiaResponse response) {
            return render(response, request);
        }
        if (result instanceof InertiaRedirect redirect) {
            return recordNonPage(request, redirect(redirect, request));
        }
        if (result instanceof InertiaPrecognition) {
            return recordNonPage(request, precognitionSuccess());
        }
        String url = ((InertiaLocation) result).url();
        InertiaReply reply = request.isInertia()
                ? InertiaReply.of(409, InertiaHeaders.LOCATION, url)
                : InertiaReply.of(302, "Location", url);
        return recordNonPage(request, reply);
    }

    /**
     * Builds the right validation error response for the request:
     * <ul>
     *     <li>Precognition ({@code Precognition: true}): filters by {@code Precognition-Validate-Only}
     *         and returns {@code 422} JSON with {@code Precognition: true}, or {@code 204} with
     *         {@code Precognition-Success: true} when no requested fields failed.</li>
     *     <li>Non-Inertia JSON clients such as {@code useHttp} ({@code Accept: application/json}):
     *         returns {@code 422} JSON with {@code message} and {@code errors}.</li>
     *     <li>Inertia visits and regular browser requests: redirects back with errors in the session.</li>
     * </ul>
     */
    public InertiaReply validationErrors(Map<String, ?> errors, InertiaRequest request) {
        Map<String, List<String>> normalized = normalizeErrors(errors);
        if (request.isPrecognition()) {
            return recordNonPage(request, precognitionErrors(normalized, request));
        }
        if (!request.isInertia() && request.wantsJson()) {
            return recordNonPage(request, unprocessable(normalized, false));
        }
        return recordNonPage(request, redirect(Inertia.back().errors(normalized), request));
    }

    /** Builds a {@code 204 No Content} Precognition success reply. */
    public InertiaReply precognitionSuccess() {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Vary", InertiaHeaders.PRECOGNITION);
        headers.put(InertiaHeaders.PRECOGNITION, "true");
        headers.put(InertiaHeaders.PRECOGNITION_SUCCESS, "true");
        return new InertiaReply(204, headers, "");
    }

    /** Adapts a redirect to what the Inertia client can follow. */
    public InertiaReply redirect(InertiaRequest request, int status, String location) {
        if (request.isInertia()) {
            if (location.contains("#") && !request.isPrefetch()) {
                return InertiaReply.of(409, InertiaHeaders.REDIRECT, location);
            }
            if (status == 302 && SEE_OTHER_METHODS.contains(request.method())) {
                return InertiaReply.of(303, "Location", location);
            }
        }
        return InertiaReply.of(status, "Location", location);
    }

    private InertiaReply redirect(InertiaRedirect redirect, InertiaRequest request) {
        if (request.isPrecognition()) {
            return redirect.errors.isEmpty()
                    ? precognitionSuccess()
                    : precognitionErrors(flattenErrors(redirect.errors), request);
        }
        if (!request.isInertia() && request.wantsJson() && !redirect.errors.isEmpty()) {
            return unprocessable(flattenErrors(redirect.errors), false);
        }
        InertiaSession session = request.session();
        if (!redirect.flash.isEmpty()) {
            Map<String, Object> flash = storedMap(session.get(FLASH));
            flash.putAll(redirect.flash);
            session.put(FLASH, flash);
        }
        if (!redirect.errors.isEmpty()) {
            session.put(ERRORS, redirect.errors);
        }
        if (redirect.clearHistory) {
            session.put(CLEAR_HISTORY, true);
        }
        if (redirect.preserveFragment) {
            session.put(PRESERVE_FRAGMENT, true);
        }
        return redirect(request, 302, target(redirect, request));
    }

    private static String target(InertiaRedirect redirect, InertiaRequest request) {
        if (redirect.back) {
            String previous = pathOf(request.header("Referer"));
            if (previous != null) {
                return previous;
            }
        }
        String url = redirect.url;
        return url.startsWith("/") && !url.startsWith("//") ? request.contextPath() + url : url;
    }

    /**
     * Path and query of the referring page. Dropping the origin keeps the redirect on this site
     * whatever the header says, and works behind a proxy that rewrites the host.
     */
    private static String pathOf(String referer) {
        int scheme = referer == null ? -1 : referer.indexOf("://");
        int start = scheme < 0 ? -1 : referer.indexOf('/', scheme + 3);
        if (start < 0) {
            return null;
        }
        String path = referer.substring(start);
        int fragment = path.indexOf('#');
        path = fragment < 0 ? path : path.substring(0, fragment);
        // "//host" and "/\host" would leave the site
        return path.startsWith("//") || path.contains("\\") ? null : path;
    }

    private InertiaReply render(InertiaResponse response, InertiaRequest request) {
        long startNanos = System.nanoTime();
        PropsResolver resolver = new PropsResolver(request, response.component, exposeSharedPropKeys);
        Map<String, Object> page = page(response, request, resolver);
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Vary", InertiaHeaders.INERTIA);

        String pageJson = json.write(page);
        if (request.isInertia()) {
            headers.put(InertiaHeaders.INERTIA, "true");
            headers.put("Content-Type", "application/json");
            recordPage(request, response.status, headers, response.component, page, resolver, startNanos);
            return new InertiaReply(response.status, headers, pageJson);
        }

        Optional<SsrMarkup> markup = response.ssr ? ssr.render(request, pageJson) : Optional.empty();
        headers.put("Content-Type", "text/html;charset=UTF-8");
        String body = markup.map(SsrMarkup::body).orElseGet(() -> clientBody(pageJson));
        InertiaDevTools.Recorded recorded = recordPage(
                request, response.status, headers, response.component, page, resolver, startNanos);
        if (recorded != null) {
            body = body + InertiaDevTools.discoveryScript(recorded.id(), request.contextPath());
        }
        String html = rootView.render(new RootView.Context(
                markup.map(SsrMarkup::head).orElseGet(() -> fallbackHead(response)),
                body,
                assets.tags(request.contextPath()),
                response.viewData,
                request,
                page));
        return new InertiaReply(response.status, headers, html);
    }

    private InertiaDevTools.Recorded recordPage(InertiaRequest request, int status, Map<String, String> headers,
                                                String component, Map<String, Object> page,
                                                PropsResolver resolver, long startNanos) {
        if (devtools == null || devtools.isReadApiRequest(request)) {
            return null;
        }
        double timingMs = (System.nanoTime() - startNanos) / 1_000_000.0;
        InertiaDevTools.Recorded recorded = devtools.record(
                request, status, headers, component, page, resolver.devtoolsProps(),
                page.get("props"), null, timingMs);
        attachDevToolsHeaders(headers, recorded, request.contextPath());
        return recorded;
    }

    private InertiaReply recordNonPage(InertiaRequest request, InertiaReply reply) {
        if (devtools == null || devtools.isReadApiRequest(request)) {
            return reply;
        }
        InertiaDevTools.Recorded recorded = devtools.record(
                request, reply.status(), reply.headers(), null, null, Map.of(), null, null, null);
        attachDevToolsHeaders(reply.headers(), recorded, request.contextPath());
        return reply;
    }

    private static void attachDevToolsHeaders(Map<String, String> headers, InertiaDevTools.Recorded recorded,
                                              String contextPath) {
        headers.put(InertiaHeaders.DEVTOOLS_ID, recorded.id());
        headers.put(InertiaHeaders.DEVTOOLS_PARENT_OUT, recorded.parentOut());
        if (contextPath != null && !contextPath.isEmpty()) {
            headers.put(InertiaHeaders.DEVTOOLS_BASE_PATH, contextPath);
        }
    }

    private String fallbackHead(InertiaResponse response) {
        if (!response.head.isEmpty()) {
            StringBuilder out = new StringBuilder();
            for (int i = 0; i < response.head.size(); i++) {
                if (i > 0) {
                    out.append('\n');
                }
                String tag = response.head.get(i);
                if (HAS_DATA_INERTIA.matcher(tag).find()) {
                    out.append(tag);
                } else {
                    out.append(OPEN_TAG.matcher(tag).replaceFirst("<$1 data-inertia=\"server-head-" + i + "\""));
                }
            }
            return out.toString();
        }
        return response.fallbackHead != null ? response.fallbackHead : fallbackHead;
    }

    private String clientBody(String pageJson) {
        // Escaping "<" rules out a closing script tag. It cannot be part of an existing JSON escape
        // sequence, whereas "/" can: some mappers already write it as "\/".
        String escapedId = rootId.replace("&", "&amp;").replace("\"", "&quot;");
        return "<script data-page=\"" + escapedId + "\" type=\"application/json\">" + pageJson.replace("<", "\\u003C")
                + "</script>\n<div id=\"" + escapedId + "\"></div>";
    }

    private Map<String, Object> page(InertiaResponse response, InertiaRequest request, PropsResolver resolver) {
        if (pageExists != null && !pageExists.test(response.component)) {
            throw new IllegalArgumentException("Inertia page component not found: " + response.component);
        }
        InertiaSession session = request.session();

        Map<String, Object> shared = new LinkedHashMap<>();
        Map<String, Object> errors = errors(take(session, ERRORS), request.header(InertiaHeaders.ERROR_BAG));
        shared.put("errors", Inertia.always(() -> errors));
        if (!response.head.isEmpty()) {
            List<String> headTags = List.copyOf(response.head);
            shared.put("head", Inertia.always(() -> headTags));
        }
        for (InertiaSharedProps provider : sharedProps) {
            Map<String, ?> props = provider.share(request);
            if (props != null) {
                shared.putAll(props);
            }
        }

        Map<String, Object> own = new LinkedHashMap<>();
        if (response.props != null) {
            own.putAll(ownProps(response.props));
        }
        own.putAll(response.extraProps);

        Object props = resolver.resolve(shared, own);

        Map<String, Object> flashData = storedMap(take(session, FLASH));
        flashData.putAll(response.flash);
        Object flash = flashData;

        boolean markBigIntegers = Objects.requireNonNullElse(response.preserveBigIntegers, preserveBigIntegers);
        if (markBigIntegers) {
            props = BigIntegers.mark(json.toTree(props));
            flash = BigIntegers.mark(json.toTree(flash));
        }

        String pageUrl = response.url != null ? response.url
                : urlResolver != null ? urlResolver.apply(request)
                : request.url();

        Map<String, Object> page = new LinkedHashMap<>();
        page.put("component", response.component);
        page.put("props", props);
        page.put("url", pageUrl);
        page.put("version", assets.version());
        page.putAll(resolver.metadata());
        putIfTrue(page, "preserveBigIntegers", markBigIntegers);
        putIfTrue(page, "clearHistory", take(session, CLEAR_HISTORY) != null || response.clearHistory);
        putIfTrue(page, "encryptHistory", response.encryptHistory != null ? response.encryptHistory : encryptHistory.test(request));
        putIfTrue(page, "preserveFragment", take(session, PRESERVE_FRAGMENT) != null);
        if (!flashData.isEmpty()) {
            page.put("flash", flash);
        }
        return page;
    }

    private Map<String, Object> ownProps(Object props) {
        if (props instanceof Map<?, ?> map) {
            Map<String, Object> result = new LinkedHashMap<>();
            map.forEach((key, value) -> result.put(String.valueOf(key), value));
            return result;
        }
        return json.toMap(props);
    }

    private Map<String, Object> errors(Object stored, String requestedBag) {
        Map<String, Object> bags = storedMap(stored);
        bags.replaceAll((bag, fields) -> {
            Map<String, Object> messages = storedMap(fields);
            if (!allErrors) {
                messages.replaceAll((field, list) -> ((List<?>) list).stream().findFirst().orElse(null));
            }
            return messages;
        });
        Object defaultBag = bags.get(InertiaRedirect.DEFAULT_BAG);
        if (defaultBag == null) {
            return bags;
        }
        return requestedBag == null || requestedBag.isBlank()
                ? storedMap(defaultBag)
                : storedMap(Map.of(requestedBag, defaultBag));
    }

    private InertiaReply precognitionErrors(Map<String, List<String>> errors, InertiaRequest request) {
        Map<String, List<String>> filtered = new LinkedHashMap<>();
        errors.forEach((field, messages) -> {
            if (request.shouldValidate(field) && !messages.isEmpty()) {
                filtered.put(field, messages);
            }
        });
        return filtered.isEmpty() ? precognitionSuccess() : unprocessable(filtered, true);
    }

    private InertiaReply unprocessable(Map<String, List<String>> errors, boolean precognition) {
        String message = errors.values().stream()
                .flatMap(List::stream)
                .findFirst()
                .orElse("Validation failed");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("message", message);
        body.put("errors", errors);
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Vary", precognition ? InertiaHeaders.PRECOGNITION : InertiaHeaders.INERTIA);
        if (precognition) {
            headers.put(InertiaHeaders.PRECOGNITION, "true");
        }
        headers.put("Content-Type", "application/json");
        return new InertiaReply(422, headers, json.write(body));
    }

    private static Map<String, List<String>> normalizeErrors(Map<String, ?> errors) {
        Map<String, List<String>> result = new LinkedHashMap<>();
        if (errors == null) {
            return result;
        }
        errors.forEach((field, value) -> {
            List<String> messages = result.computeIfAbsent(field, k -> new ArrayList<>());
            if (value instanceof Collection<?> many) {
                many.forEach(item -> messages.add(String.valueOf(item)));
            } else if (value != null) {
                messages.add(String.valueOf(value));
            }
        });
        return result;
    }

    private static Map<String, List<String>> flattenErrors(Map<String, Map<String, List<String>>> bags) {
        Map<String, List<String>> defaultBag = bags.get(InertiaRedirect.DEFAULT_BAG);
        if (defaultBag != null) {
            return defaultBag;
        }
        Map<String, List<String>> merged = new LinkedHashMap<>();
        bags.values().forEach(bag -> bag.forEach((field, messages) ->
                merged.computeIfAbsent(field, k -> new ArrayList<>()).addAll(messages)));
        return merged;
    }

    /** A mutable copy of a map this class stored earlier; empty for {@code null}. */
    private static Map<String, Object> storedMap(Object stored) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (stored instanceof Map<?, ?> map) {
            map.forEach((key, value) -> result.put((String) key, value));
        }
        return result;
    }

    private static Object take(InertiaSession session, String key) {
        Object value = session.get(key);
        if (value != null) {
            session.remove(key);
        }
        return value;
    }

    private static void putIfTrue(Map<String, Object> page, String key, boolean value) {
        if (value) {
            page.put(key, true);
        }
    }

    public static final class Builder {

        private final JsonCodec json;
        private final RootView rootView;
        private AssetProvider assets = AssetProvider.none();
        private SsrGateway ssr = SsrGateway.disabled();
        private String rootId = "app";
        private String fallbackHead = "";
        private final List<InertiaSharedProps> sharedProps = new ArrayList<>();
        private Predicate<InertiaRequest> encryptHistory = request -> false;
        private boolean preserveBigIntegers;
        private boolean allErrors;
        private boolean exposeSharedPropKeys = true;
        private Function<InertiaRequest, String> urlResolver;
        private Predicate<String> pageExists;
        private List<Path> pagePaths;
        private List<String> pageExtensions;
        private InertiaDevTools devtools;

        private Builder(JsonCodec json, RootView rootView) {
            this.json = Objects.requireNonNull(json, "json");
            this.rootView = Objects.requireNonNull(rootView, "rootView");
        }

        public Builder assets(AssetProvider assets) {
            this.assets = Objects.requireNonNull(assets);
            return this;
        }

        public Builder ssr(SsrGateway ssr) {
            this.ssr = Objects.requireNonNull(ssr);
            return this;
        }

        /** HTML {@code id} of the root element and {@code data-page} script attribute. Defaults to {@code app}. */
        public Builder rootId(String rootId) {
            if (rootId == null || rootId.isBlank()) {
                throw new IllegalArgumentException("rootId must not be blank");
            }
            this.rootId = rootId;
            return this;
        }

        /** Fallback {@code {{ inertiaHead }}} HTML when a page is not rendered on the server. */
        public Builder fallbackHead(String fallbackHead) {
            this.fallbackHead = Objects.requireNonNull(fallbackHead, "fallbackHead");
            return this;
        }

        /** Adds shared props. Later providers win when keys collide. */
        public Builder share(InertiaSharedProps props) {
            this.sharedProps.add(Objects.requireNonNull(props));
            return this;
        }

        /** Encrypts history state by default. */
        public Builder encryptHistory(boolean encrypt) {
            this.encryptHistory = request -> encrypt;
            return this;
        }

        /** Encrypts history state for matching requests (for example, a route group). */
        public Builder encryptHistory(Predicate<InertiaRequest> encrypt) {
            this.encryptHistory = Objects.requireNonNull(encrypt, "encrypt");
            return this;
        }

        /** Sends integers outside JavaScript's safe range as {@code BigInt} markers by default. */
        public Builder preserveBigIntegers(boolean preserve) {
            this.preserveBigIntegers = preserve;
            return this;
        }

        /** Sends every message of an invalid field as an array, instead of only the first as a string. */
        public Builder allErrors(boolean all) {
            this.allErrors = all;
            return this;
        }

        /** Whether to include {@code sharedProps} keys in the page object (used by instant visits). Defaults to {@code true}. */
        public Builder exposeSharedPropKeys(boolean expose) {
            this.exposeSharedPropKeys = expose;
            return this;
        }

        /** Customizes the {@code url} field of every rendered page (unless overridden per response). */
        public Builder urlResolver(Function<InertiaRequest, String> urlResolver) {
            this.urlResolver = urlResolver;
            return this;
        }

        /** Verifies that each rendered page component exists before rendering, throwing {@link IllegalArgumentException} otherwise. */
        public Builder ensurePagesExist(Predicate<String> pageExists) {
            this.pageExists = pageExists;
            this.pagePaths = null;
            this.pageExtensions = null;
            return this;
        }

        /**
         * Verifies that each rendered page component exists under one of {@code paths} with one of
         * {@code extensions}. When none of {@code paths} exist on disk (for example, inside a
         * packaged production JAR), falls back to checking the built asset manifest.
         */
        public Builder ensurePagesExist(List<Path> paths, List<String> extensions) {
            this.pageExists = null;
            this.pagePaths = List.copyOf(Objects.requireNonNull(paths, "paths"));
            this.pageExtensions = List.copyOf(Objects.requireNonNull(extensions, "extensions"));
            return this;
        }

        private Predicate<String> buildPageExists(AssetProvider assets) {
            if (pageExists != null) {
                return pageExists;
            }
            if (pagePaths == null) {
                return null;
            }
            List<Path> dirs = pagePaths;
            List<String> exts = pageExtensions;
            return component -> {
                boolean anyDirOnDisk = false;
                for (Path dir : dirs) {
                    Path normalizedDir = dir.toAbsolutePath().normalize();
                    if (Files.isDirectory(normalizedDir)) {
                        anyDirOnDisk = true;
                        for (String ext : exts) {
                            String suffix = ext.startsWith(".") ? ext : "." + ext;
                            Path candidate = normalizedDir.resolve(component + suffix).normalize();
                            if (candidate.startsWith(normalizedDir) && Files.isRegularFile(candidate)) {
                                return true;
                            }
                        }
                    }
                }
                if (!anyDirOnDisk) {
                    Optional<Boolean> inManifest = assets.hasComponent(component, exts);
                    if (inManifest.isPresent()) {
                        return inManifest.get();
                    }
                }
                return false;
            };
        }

        /** Enables Inertia DevTools recording and the {@code /_inertia/devtools/entries} Read API. */
        public Builder devtools(InertiaDevTools devtools) {
            this.devtools = devtools;
            return this;
        }

        public InertiaEngine build() {
            return new InertiaEngine(this);
        }
    }
}
