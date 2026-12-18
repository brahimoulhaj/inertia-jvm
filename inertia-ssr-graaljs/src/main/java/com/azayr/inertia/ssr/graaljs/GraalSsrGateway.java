package com.azayr.inertia.ssr.graaljs;

import com.azayr.inertia.InertiaRequest;
import com.azayr.inertia.JsonCodec;
import com.azayr.inertia.ssr.SsrErrorListener;
import com.azayr.inertia.ssr.SsrException;
import com.azayr.inertia.ssr.SsrGateway;
import com.azayr.inertia.ssr.SsrMarkup;
import org.graalvm.polyglot.Context;
import org.graalvm.polyglot.Engine;
import org.graalvm.polyglot.HostAccess;
import org.graalvm.polyglot.Source;
import org.graalvm.polyglot.Value;
import org.graalvm.polyglot.proxy.ProxyExecutable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Renders Inertia pages in-process on the JVM using GraalJS, without a Node.js child process.
 *
 * <p>The JavaScript bundle must define {@code globalThis.__inertiaRender(pageJson)} (or the custom
 * function name configured on the builder) returning a JSON string or Promise resolving to JSON
 * with {@code head} (a string or array of strings) and {@code body} (a string).
 *
 * <p>A shared Graal {@link Engine} compiles the bundle once and serves a fixed pool of isolated
 * {@link Context} instances so concurrent HTTP requests render safely. Close the gateway on
 * application shutdown to release all polyglot contexts and the engine.
 */
public final class GraalSsrGateway implements SsrGateway, AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(GraalSsrGateway.class);

    /** Default global function invoked to render a page JSON string. */
    public static final String DEFAULT_RENDER_FUNCTION = "__inertiaRender";

    private static final String SHIMS = """
            globalThis.process = { env: { NODE_ENV: 'production' }, cwd: () => '/' };
            globalThis.node_process = { default: globalThis.process, env: globalThis.process.env, cwd: globalThis.process.cwd };
            globalThis.window = undefined;
            globalThis.document = undefined;
            if (typeof globalThis.console === 'undefined') {
                globalThis.console = { log(){}, warn(){}, error(){}, info(){}, debug(){} };
            }
            if (typeof globalThis.queueMicrotask === 'undefined') {
                globalThis.queueMicrotask = (fn) => Promise.resolve().then(fn);
            }
            if (typeof globalThis.setTimeout === 'undefined') {
                globalThis.setTimeout = (fn) => { fn(); return 0; };
                globalThis.clearTimeout = () => {};
            }
            if (typeof globalThis.performance === 'undefined') {
                globalThis.performance = { now: () => Date.now() };
            }
            if (typeof globalThis.FormData === 'undefined') {
                globalThis.FormData = class FormData {};
            }
            if (typeof globalThis.Blob === 'undefined') {
                globalThis.Blob = class Blob {};
            }
            if (typeof globalThis.File === 'undefined') {
                globalThis.File = class File extends globalThis.Blob {};
            }
            if (typeof globalThis.TextEncoder === 'undefined') {
                globalThis.TextEncoder = class TextEncoder {
                    encode(str = '') {
                        const out = [];
                        for (let i = 0; i < str.length; i++) {
                            let c = str.charCodeAt(i);
                            if (c < 0x80) out.push(c);
                            else if (c < 0x800) out.push(0xc0 | (c >> 6), 0x80 | (c & 0x3f));
                            else if (c >= 0xd800 && c <= 0xdbff && i + 1 < str.length) {
                                const c2 = str.charCodeAt(++i);
                                const cp = 0x10000 + (((c & 0x3ff) << 10) | (c2 & 0x3ff));
                                out.push(0xf0 | (cp >> 18), 0x80 | ((cp >> 12) & 0x3f), 0x80 | ((cp >> 6) & 0x3f), 0x80 | (cp & 0x3f));
                            } else {
                                out.push(0xe0 | (c >> 12), 0x80 | ((c >> 6) & 0x3f), 0x80 | (c & 0x3f));
                            }
                        }
                        return new Uint8Array(out);
                    }
                };
            }
            if (typeof globalThis.TextDecoder === 'undefined') {
                globalThis.TextDecoder = class TextDecoder {
                    decode(bytes) {
                        if (!bytes) return '';
                        const arr = bytes instanceof Uint8Array ? bytes : new Uint8Array(bytes);
                        let res = '';
                        for (let i = 0; i < arr.length; i++) res += String.fromCharCode(arr[i]);
                        return res;
                    }
                };
            }
            if (typeof globalThis.URLSearchParams === 'undefined') {
                globalThis.URLSearchParams = class URLSearchParams {
                    constructor(init = '') {
                        this._entries = [];
                        if (typeof init === 'string') {
                            const s = init.startsWith('?') ? init.slice(1) : init;
                            if (s) {
                                for (const part of s.split('&')) {
                                    const [k, v = ''] = part.split('=');
                                    this._entries.push([decodeURIComponent(k), decodeURIComponent(v)]);
                                }
                            }
                        } else if (init && typeof init === 'object') {
                            for (const [k, v] of Object.entries(init)) this._entries.push([k, String(v)]);
                        }
                    }
                    get(k) { const f = this._entries.find(([ek]) => ek === k); return f ? f[1] : null; }
                    has(k) { return this._entries.some(([ek]) => ek === k); }
                    set(k, v) { this.delete(k); this._entries.push([k, String(v)]); }
                    append(k, v) { this._entries.push([k, String(v)]); }
                    delete(k) { this._entries = this._entries.filter(([ek]) => ek !== k); }
                    entries() { return this._entries[Symbol.iterator](); }
                    [Symbol.iterator]() { return this.entries(); }
                    toString() { return this._entries.map(([k, v]) => encodeURIComponent(k) + '=' + encodeURIComponent(v)).join('&'); }
                };
            }
            if (typeof globalThis.URL === 'undefined') {
                globalThis.URL = class URL {
                    constructor(input, base) {
                        const raw = base && !/^[a-zA-Z][a-zA-Z0-9+.-]*:/.test(input)
                            ? base.replace(/\\/$/, '') + (input.startsWith('/') ? input : '/' + input)
                            : input;
                        const match = raw.match(/^([a-zA-Z][a-zA-Z0-9+.-]*:)?(\\/\\/([^\\/?#]*))?([^?#]*)(\\?[^#]*)?(#.*)?$/);
                        this.protocol = (match && match[1]) || 'http:';
                        this.host = (match && match[3]) || '';
                        this.hostname = this.host.split(':')[0] || '';
                        this.port = this.host.split(':')[1] || '';
                        this.pathname = (match && match[4]) || '/';
                        this.search = (match && match[5]) || '';
                        this.hash = (match && match[6]) || '';
                        this.origin = this.protocol + '//' + this.host;
                        this.searchParams = new URLSearchParams(this.search);
                    }
                    get href() {
                        const q = this.searchParams.toString();
                        return this.origin + this.pathname + (q ? '?' + q : '') + this.hash;
                    }
                    toString() { return this.href; }
                };
            }
            """;

    private final JsonCodec json;
    private final String renderFunction;
    private final boolean throwOnError;
    private final SsrErrorListener onError;
    private final int poolSize;
    private final Engine engine;
    private final Source shimSource;
    private final Source bundleSource;
    private final BlockingQueue<Context> pool;
    private final AtomicLong renders = new AtomicLong();
    private final AtomicLong errors = new AtomicLong();
    private final AtomicBoolean closed = new AtomicBoolean();

    private GraalSsrGateway(Builder builder) {
        this.json = builder.json;
        this.renderFunction = builder.renderFunction;
        this.throwOnError = builder.throwOnError;
        this.onError = builder.onError;
        this.poolSize = builder.poolSize;
        this.engine = Engine.newBuilder("js")
                .option("engine.WarnInterpreterOnly", "false")
                .build();
        this.shimSource = Source.newBuilder("js", SHIMS, "inertia-shims.js").buildLiteral();
        this.bundleSource = Source.newBuilder("js", builder.bundleCode, builder.bundleName).buildLiteral();
        this.pool = new ArrayBlockingQueue<>(builder.poolSize);
        for (int i = 0; i < builder.poolSize; i++) {
            pool.add(createContext());
        }
    }

    /** Creates a builder for an in-process GraalJS SSR gateway. */
    public static Builder builder(JsonCodec json) {
        return new Builder(json);
    }

    private Context createContext() {
        Context context = Context.newBuilder("js")
                .engine(engine)
                .allowHostAccess(HostAccess.EXPLICIT)
                .build();
        context.eval(shimSource);
        context.eval(bundleSource);
        return context;
    }

    @Override
    public Optional<SsrMarkup> render(InertiaRequest request, String pageJson) {
        Context context = null;
        try {
            context = pool.take();
            Value fn = context.getBindings("js").getMember(renderFunction);
            if (fn == null || !fn.canExecute()) {
                throw new IllegalStateException(
                        "GraalJS SSR bundle does not define globalThis." + renderFunction);
            }

            Value outcome = fn.execute(pageJson);
            String resultJson = awaitResult(outcome);
            if (resultJson == null) {
                return Optional.empty();
            }

            if (!(json.read(resultJson) instanceof Map<?, ?> result)
                    || !(result.get("body") instanceof String body)) {
                return Optional.empty();
            }

            String head;
            Object rawHead = result.get("head");
            if (rawHead instanceof String s) {
                head = s;
            } else if (rawHead instanceof List<?> elements) {
                head = elements.stream().map(String::valueOf).collect(Collectors.joining("\n"));
            } else {
                head = "";
            }
            renders.incrementAndGet();
            return Optional.of(new SsrMarkup(head, body));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        } catch (RuntimeException e) {
            errors.incrementAndGet();
            if (onError != null) {
                onError.onError(request, e);
            }
            if (throwOnError) {
                throw e instanceof SsrException se ? se : new SsrException("Inertia GraalJS SSR failed", e);
            }
            log.warn("Inertia GraalJS SSR failed, the client renders the page instead: {}", e.toString());
            return Optional.empty();
        } finally {
            if (context != null) {
                pool.offer(context);
            }
        }
    }

    private static String awaitResult(Value outcome) {
        if (outcome == null || outcome.isNull()) {
            return null;
        }
        if (outcome.isString()) {
            return outcome.asString();
        }
        if (outcome.canInvokeMember("then")) {
            AtomicReference<String> resolved = new AtomicReference<>();
            AtomicReference<String> rejected = new AtomicReference<>();

            ProxyExecutable onResolve = args -> {
                if (args.length > 0 && args[0].isString()) {
                    resolved.set(args[0].asString());
                }
                return null;
            };
            ProxyExecutable onReject = args -> {
                rejected.set(args.length > 0 ? args[0].toString() : "Promise rejected");
                return null;
            };

            outcome.invokeMember("then", onResolve, onReject);

            if (rejected.get() != null) {
                throw new IllegalStateException("SSR render rejected: " + rejected.get());
            }
            return resolved.get();
        }
        throw new IllegalStateException(
                "Expected SSR render function to return a JSON string or Promise, got: " + outcome.getMetaSimpleName());
    }

    /** Configured number of pooled GraalJS contexts. */
    public int poolSize() {
        return poolSize;
    }

    /** Number of idle GraalJS contexts currently available in the pool. */
    public int availableContexts() {
        return pool.size();
    }

    /** Total number of pages rendered successfully. */
    public long renderCount() {
        return renders.get();
    }

    /** Total number of failed render attempts. */
    public long errorCount() {
        return errors.get();
    }

    @Override
    public boolean isHealthy() {
        return !closed.get();
    }

    @Override
    public Map<String, Object> healthDetails() {
        return Map.of(
                "engine", "graaljs",
                "poolSize", poolSize,
                "availableContexts", pool.size(),
                "renders", renders.get(),
                "errors", errors.get());
    }

    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            Context ctx;
            while ((ctx = pool.poll()) != null) {
                ctx.close(true);
            }
            engine.close(true);
        }
    }

    /** Configures a {@link GraalSsrGateway}. */
    public static final class Builder {

        private final JsonCodec json;
        private String bundleCode;
        private String bundleName = "ssr-bundle.js";
        private int poolSize = Math.max(1, Math.min(2, Runtime.getRuntime().availableProcessors()));
        private String renderFunction = DEFAULT_RENDER_FUNCTION;
        private boolean throwOnError;
        private SsrErrorListener onError;

        private Builder(JsonCodec json) {
            this.json = Objects.requireNonNull(json, "json");
        }

        /** Loads the SSR bundle from raw JavaScript source code. */
        public Builder bundleSource(String code) {
            this.bundleCode = Objects.requireNonNull(code, "code");
            return this;
        }

        /** Loads the SSR bundle from a file on disk. */
        public Builder bundlePath(Path path) {
            Objects.requireNonNull(path, "path");
            try {
                this.bundleCode = Files.readString(path, StandardCharsets.UTF_8);
                this.bundleName = path.getFileName().toString();
                return this;
            } catch (IOException e) {
                throw new UncheckedIOException("Failed to read GraalJS SSR bundle at " + path, e);
            }
        }

        /** Loads the SSR bundle from a stream supplier (such as a classpath resource). */
        public Builder bundleStream(String name, Supplier<InputStream> streamSupplier) {
            Objects.requireNonNull(streamSupplier, "streamSupplier");
            try (InputStream in = streamSupplier.get()) {
                if (in == null) {
                    throw new IllegalStateException("GraalJS SSR bundle not found: " + name);
                }
                this.bundleCode = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                this.bundleName = name != null ? name : "ssr-bundle.js";
                return this;
            } catch (IOException e) {
                throw new UncheckedIOException("Failed to read GraalJS SSR bundle: " + name, e);
            }
        }

        /** Loads the SSR bundle from a classpath resource. */
        public Builder classpathBundle(String resourcePath) {
            return classpathBundle(resourcePath, Thread.currentThread().getContextClassLoader());
        }

        /** Loads the SSR bundle from a classpath resource using the given class loader. */
        public Builder classpathBundle(String resourcePath, ClassLoader classLoader) {
            Objects.requireNonNull(resourcePath, "resourcePath");
            String normalized = resourcePath.startsWith("/") ? resourcePath.substring(1) : resourcePath;
            ClassLoader loader = classLoader != null ? classLoader : GraalSsrGateway.class.getClassLoader();
            return bundleStream(normalized, () -> loader.getResourceAsStream(normalized));
        }

        /** Sets the number of pooled GraalJS contexts. Defaults to up to 2. */
        public Builder poolSize(int poolSize) {
            if (poolSize < 1) {
                throw new IllegalArgumentException("poolSize must be at least 1, got " + poolSize);
            }
            this.poolSize = poolSize;
            return this;
        }

        /** Sets the global function name called on each render. Defaults to {@value #DEFAULT_RENDER_FUNCTION}. */
        public Builder renderFunction(String renderFunction) {
            this.renderFunction = Objects.requireNonNull(renderFunction, "renderFunction");
            return this;
        }

        /** When true, render failures throw {@link SsrException} instead of falling back to the client. */
        public Builder throwOnError(boolean throwOnError) {
            this.throwOnError = throwOnError;
            return this;
        }

        /** Listener notified when rendering fails. */
        public Builder onError(SsrErrorListener onError) {
            this.onError = onError;
            return this;
        }

        public GraalSsrGateway build() {
            if (bundleCode == null) {
                throw new IllegalStateException("No SSR bundle configured; call classpathBundle, bundlePath, or bundleSource");
            }
            return new GraalSsrGateway(this);
        }
    }
}
