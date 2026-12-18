package com.azayr.inertia.ktor

import com.azayr.inertia.InertiaEngine
import com.azayr.inertia.InertiaRequest
import com.azayr.inertia.JsonCodec
import com.azayr.inertia.devtools.InertiaDevTools
import com.azayr.inertia.ssr.HttpSsrGateway
import com.azayr.inertia.ssr.SsrGateway
import com.azayr.inertia.ssr.SsrProcess
import com.azayr.inertia.view.HtmlTemplate
import com.azayr.inertia.view.RootView
import com.azayr.inertia.vite.AssetProvider
import com.azayr.inertia.vite.ViteAssets
import io.ktor.server.application.ApplicationCall
import io.ktor.utils.io.KtorDsl
import kotlinx.coroutines.runBlocking
import java.nio.file.Path
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

/** Configuration of [InertiaPlugin]. */
@KtorDsl
public class InertiaPluginConfig {

    /** Converts props to JSON. Use `JacksonCodec` for Jackson 3. */
    public var json: JsonCodec = KotlinxCodec()

    /** Classpath resource of the HTML document of full page loads. */
    public var rootTemplate: String = "templates/app.html"

    /** HTML `id` of the root element and `data-page` script. */
    public var rootId: String = "app"

    /** Renders the HTML document with a template engine, instead of [rootTemplate]. */
    public var rootView: RootView? = null

    /** Replaces the default Vite [AssetProvider]. */
    public var assets: AssetProvider? = null

    /** Overrides the asset version (e.g. a release hash) while keeping Vite asset tags. */
    public var version: (() -> String)? = null

    /** Encrypts page data in the browser history by default. */
    public var encryptHistory: Boolean = false

    /** Sends integers JavaScript cannot represent as `BigInt` by default. */
    public var preserveBigIntegers: Boolean = false

    /** Sends all messages of an invalid field as a list, instead of just the first. */
    public var allErrors: Boolean = false

    /** Whether to include `sharedProps` keys in the page object (used by instant visits). */
    public var exposeSharedPropKeys: Boolean = true

    /** Customizes the `url` field of every rendered page (unless overridden per response). */
    public var urlResolver: ((ApplicationCall) -> String)? = null

    /**
     * Parses a Ktor `RequestValidation` reason string into a `(field, message)` pair.
     * Defaults to splitting on the first `:` (`"email: Invalid"` → `"email" to "Invalid"`), or
     * keying under `"error"` when there is no colon.
     */
    public var validationErrorParser: (String) -> Pair<String, String> = { reason ->
        val colon = reason.indexOf(':')
        if (colon > 0) {
            reason.substring(0, colon).trim() to reason.substring(colon + 1).trim()
        } else {
            "error" to reason
        }
    }

    private var encryptHistoryPredicate: ((ApplicationCall) -> Boolean)? = null
    private val vite = ViteConfig()
    private val ssr = SsrConfig()
    private val pages = PagesConfig()
    private val devtools = DevToolsConfig()
    internal val csrf: CsrfConfig = CsrfConfig()
    private val shared = mutableListOf<suspend (ApplicationCall) -> Map<String, Any?>>()

    /** Encrypts history state for matching calls (for example, a group of routes). */
    public fun encryptHistory(predicate: (call: ApplicationCall) -> Boolean) {
        encryptHistoryPredicate = predicate
    }

    /** Enables and configures double-submit `XSRF-TOKEN` cookie CSRF protection. */
    public fun csrf(configure: CsrfConfig.() -> Unit = {}) {
        csrf.enabled = true
        csrf.configure()
    }

    /** Adds props to every page. A page's own prop wins when names collide, then the last one shared. */
    public fun share(props: suspend (call: ApplicationCall) -> Map<String, Any?>) {
        shared += props
    }

    /** Configures frontend assets. */
    public fun vite(configure: ViteConfig.() -> Unit) {
        vite.configure()
    }

    /** Configures page component verification. */
    public fun pages(configure: PagesConfig.() -> Unit) {
        pages.configure()
    }

    /** Enables and configures Inertia DevTools recording and Read API (development only). */
    public fun devtools(configure: DevToolsConfig.() -> Unit = {}) {
        devtools.enabled = true
        devtools.configure()
    }

    /** Enables and configures server-side rendering. */
    public fun ssr(configure: SsrConfig.() -> Unit = {}) {
        ssr.enabled = true
        ssr.configure()
    }

    internal fun ssrProcess(): SsrProcess? = ssr.process

    internal fun ssrCloseable(): AutoCloseable? = ssr.gateway as? AutoCloseable

    internal fun engine(classLoader: ClassLoader): InertiaEngine {
        val baseAssets = assets ?: vite.build(json, classLoader)
        val resolvedAssets = version?.let { custom -> baseAssets.withVersion(custom) } ?: baseAssets
        val builder = InertiaEngine.builder(json, rootView ?: template(classLoader))
            .assets(resolvedAssets)
            .ssr(ssr.build(json, resolvedAssets))
            .devtools(if (devtools.enabled) InertiaDevTools(devtools.maxEntriesPerTab, devtools.ttl.toJavaDuration()) else null)
            .rootId(rootId)
            .fallbackHead(ssr.fallbackHead)
            .preserveBigIntegers(preserveBigIntegers)
            .allErrors(allErrors)
            .exposeSharedPropKeys(exposeSharedPropKeys)
        val encryptPred = encryptHistoryPredicate
        if (encryptHistory) {
            builder.encryptHistory(true)
        } else if (encryptPred != null) {
            builder.encryptHistory { request -> encryptPred(checkNotNull(request.unwrap(ApplicationCall::class.java))) }
        }
        urlResolver?.let { resolver ->
            builder.urlResolver { request -> resolver(checkNotNull(request.unwrap(ApplicationCall::class.java))) }
        }
        pages.applyTo(builder)
        shared.forEach { props ->
            builder.share { request ->
                val call = checkNotNull(request.unwrap(ApplicationCall::class.java))
                runBlocking { props(call) }
            }
        }
        return builder.build()
    }

    private fun template(classLoader: ClassLoader): RootView {
        val resource = checkNotNull(classLoader.getResource(rootTemplate)) {
            "The Inertia root template $rootTemplate is not on the classpath. Create it or set rootTemplate."
        }
        return HtmlTemplate(resource.readText())
    }

    /** Inertia DevTools browser extension integration (development only). */
    @KtorDsl
    public class DevToolsConfig internal constructor() {

        internal var enabled: Boolean = false

        /** Maximum number of recorded entries kept per browser tab. */
        public var maxEntriesPerTab: Int = 50

        /** How long recorded entries are retained before eviction. */
        public var ttl: Duration = 30.minutes
    }

    /** Double-submit CSRF cookie protection (`XSRF-TOKEN` cookie + `X-XSRF-TOKEN` header). */
    @KtorDsl
    public class CsrfConfig internal constructor() {

        internal var enabled: Boolean = false
        internal var excluded: (ApplicationCall) -> Boolean = { false }

        /** Cookie name read by the Inertia client. */
        public var cookieName: String = "XSRF-TOKEN"

        /** Request header name sent back by the Inertia client. */
        public var headerName: String = "X-XSRF-TOKEN"

        /** Cookie path. */
        public var path: String = "/"

        /** Marks the cookie `Secure` (enable when serving over HTTPS). */
        public var secure: Boolean = false

        /** Skips CSRF verification for matching calls (such as webhooks). */
        public fun except(predicate: (call: ApplicationCall) -> Boolean) {
            excluded = predicate
        }
    }

    /** Page component existence checks. */
    @KtorDsl
    public class PagesConfig internal constructor() {

        /** Whether to verify that each rendered page component exists on disk. */
        public var ensureExist: Boolean = false

        /** Directories searched for page components. */
        public var paths: List<Path> = listOf(Path.of("src/main/frontend/Pages"))

        /** File extensions accepted for page components. */
        public var extensions: List<String> = listOf(".tsx", ".ts", ".jsx", ".js", ".vue", ".svelte")

        /** Custom existence check; takes precedence over [paths] and [extensions]. */
        public var exists: ((String) -> Boolean)? = null

        internal fun applyTo(builder: InertiaEngine.Builder) {
            val custom = exists
            if (custom != null) {
                builder.ensurePagesExist(custom)
            } else if (ensureExist) {
                builder.ensurePagesExist(paths, extensions)
            }
        }
    }

    /** Frontend assets, loaded from the Vite dev server while it runs and from the build otherwise. */
    @KtorDsl
    public class ViteConfig internal constructor() {

        /** Whether to add tags for Vite assets. */
        public var enabled: Boolean = true

        /** Entry module, relative to the Vite root. */
        public var entry: String = "main.tsx"

        /** File that holds the dev server's URL while it runs. */
        public var hotFile: Path = Path.of("vite.hot")

        /** Classpath resource of the build manifest. Its hash is the asset version. */
        public var manifest: String = "static/.vite/manifest.json"

        /** Base URL of the built assets, such as a CDN; the application's root path by default. */
        public var assetUrl: String? = null

        /** Whether to set up React Fast Refresh; by default, for `.jsx` and `.tsx` entries. */
        public var reactRefresh: Boolean? = null

        internal fun build(json: JsonCodec, classLoader: ClassLoader): AssetProvider =
            if (enabled) {
                ViteAssets(json, hotFile, entry, { classLoader.getResourceAsStream(manifest) }, assetUrl, reactRefresh)
            } else {
                AssetProvider.none()
            }
    }

    /** Server-side rendering. When it fails, the error is logged and the browser renders the page. */
    @KtorDsl
    public class SsrConfig internal constructor() {

        internal var enabled = false
        internal var process: SsrProcess? = null
        private var excluded: (ApplicationCall) -> Boolean = { false }

        /** Render endpoint of the SSR server. The Vite dev server is used while it runs. */
        public var url: String = "http://127.0.0.1:13714/render"

        /** Health endpoint of the SSR server. Defaults to `/health` next to [url]. */
        public var healthUrl: String? = null

        /** How long to wait for a rendered page. */
        public var timeout: Duration = 3.seconds

        /** Whether a failed render fails the request. */
        public var throwOnError: Boolean = false

        /** HTML placed in `{{ inertiaHead }}` when SSR is skipped or fails. */
        public var fallbackHead: String = ""

        /** Extra HTTP headers sent with SSR requests. */
        public var headers: Map<String, String> = emptyMap()

        /** Number of retries for transient SSR failures. */
        public var retries: Int = 0

        /** Delay between retries. */
        public var retryDelay: Duration = 100.milliseconds

        /** Listener notified when SSR rendering fails. */
        public var onError: ((InertiaRequest, Throwable) -> Unit)? = null

        /** Custom SSR gateway, such as `GraalSsrGateway` from `inertia-ssr-graaljs`. */
        public var gateway: SsrGateway? = null

        /** Leaves matching calls to the browser. */
        public fun except(predicate: (call: ApplicationCall) -> Boolean) {
            excluded = predicate
        }

        /** Runs the SSR server as a child process for as long as the application. */
        public fun process(command: String = "node", entry: Path = Path.of("build/ssr/main.js")) {
            process = SsrProcess(command, entry)
        }

        internal fun build(json: JsonCodec, assets: AssetProvider): SsrGateway =
            if (enabled) {
                val base = gateway ?: HttpSsrGateway.builder(json, assets)
                    .url(url)
                    .healthUrl(healthUrl)
                    .timeout(timeout.toJavaDuration())
                    .throwOnError(throwOnError)
                    .headers(headers)
                    .retries(retries)
                    .retryDelay(retryDelay.toJavaDuration())
                    .onError(onError?.let { listener -> { req, err -> listener(req, err) } })
                    .build()
                base.except { request -> excluded(checkNotNull(request.unwrap(ApplicationCall::class.java))) }
            } else {
                SsrGateway.disabled()
            }
    }
}
