package com.azayr.inertia.spring;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.core.io.Resource;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Settings of the Inertia adapter.
 *
 * @param rootTemplate         HTML document of full page loads
 * @param rootId               HTML {@code id} of the root element and {@code data-page} script
 * @param encryptHistory       whether clients encrypt page data in the browser history by default
 * @param preserveBigIntegers  whether integers outside JavaScript's safe range are sent as BigInt values
 * @param allErrors            whether invalid fields get all their messages as an array, instead of the first one
 * @param exposeSharedPropKeys whether to include {@code sharedProps} keys in the page object
 */
@ConfigurationProperties("inertia")
public record InertiaProperties(
        @DefaultValue("classpath:/templates/app.html") Resource rootTemplate,
        @DefaultValue("app") String rootId,
        @DefaultValue("false") boolean encryptHistory,
        @DefaultValue List<String> encryptHistoryPaths,
        @DefaultValue("false") boolean preserveBigIntegers,
        @DefaultValue("false") boolean allErrors,
        @DefaultValue("true") boolean exposeSharedPropKeys,
        @DefaultValue Pages pages,
        @DefaultValue Vite vite,
        @DefaultValue Ssr ssr,
        @DefaultValue Live live,
        @DefaultValue Devtools devtools) {

    /**
     * Live props transport settings.
     */
    public record Live(@DefaultValue Sse sse) {

        /**
         * Opt-in Server-Sent Events (SSE) broker and stream endpoint.
         *
         * @param enabled whether to register {@link InertiaSseBroker} and expose the SSE endpoint
         * @param path    base path of the SSE stream endpoint (receives {@code /{channel}})
         * @param timeout emitter timeout; {@code 0s} means no timeout
         */
        public record Sse(
                @DefaultValue("false") boolean enabled,
                @DefaultValue("/_inertia/sse") String path,
                @DefaultValue("0s") Duration timeout) {
        }
    }

    /**
     * Inertia DevTools browser extension integration (development only).
     *
     * @param enabled          whether to record entries and expose the {@code /_inertia/devtools/entries} Read API
     * @param maxEntriesPerTab maximum number of recorded entries kept per browser tab
     * @param ttl              how long recorded entries are retained before eviction
     */
    public record Devtools(
            @DefaultValue("false") boolean enabled,
            @DefaultValue("50") int maxEntriesPerTab,
            @DefaultValue("30m") Duration ttl) {
    }

    /**
     * Page component verification.
     *
     * @param ensureExist whether to verify that each rendered page component exists on disk
     * @param paths       directories searched for page components
     * @param extensions  file extensions accepted for page components
     */
    public record Pages(
            @DefaultValue("false") boolean ensureExist,
            @DefaultValue("src/main/frontend/Pages") List<Path> paths,
            @DefaultValue({".tsx", ".ts", ".jsx", ".js", ".vue", ".svelte"}) List<String> extensions) {
    }

    /**
     * Frontend assets.
     *
     * @param enabled      whether to load assets built or served by Vite
     * @param hotFile      file that holds the URL of the Vite dev server while it runs
     * @param entry        entry module, relative to the Vite root
     * @param manifest     manifest of the Vite build
     * @param assetUrl     base URL of the built assets, such as a CDN; the context path by default
     * @param reactRefresh whether to set up React Fast Refresh; by default, for .jsx and .tsx entries
     */
    public record Vite(
            @DefaultValue("true") boolean enabled,
            @DefaultValue("vite.hot") Path hotFile,
            @DefaultValue("main.tsx") String entry,
            @DefaultValue("classpath:/static/.vite/manifest.json") Resource manifest,
            String assetUrl,
            Boolean reactRefresh) {
    }

    /**
     * Server-side rendering.
     *
     * @param enabled      whether to render full page loads on the server
     * @param url          render endpoint of the SSR server; the Vite dev server is used while it runs
     * @param healthUrl    health endpoint of the SSR server; defaults to {@code /health} next to {@code url}
     * @param timeout      how long to wait for a rendered page
     * @param except       path patterns to leave to the client, such as /admin/**
     * @param throwOnError whether a failed render fails the request, instead of leaving it to the client
     * @param fallbackHead HTML placed in {@code {{ inertiaHead }}} when SSR is skipped or fails
     * @param headers      extra HTTP headers sent with SSR requests
     * @param retries      number of retries for transient SSR failures
     * @param retryDelay   delay between retries
     */
    public record Ssr(
            @DefaultValue("false") boolean enabled,
            @DefaultValue("http://127.0.0.1:13714/render") String url,
            String healthUrl,
            @DefaultValue("3s") Duration timeout,
            @DefaultValue List<String> except,
            @DefaultValue("false") boolean throwOnError,
            @DefaultValue("") String fallbackHead,
            @DefaultValue Map<String, String> headers,
            @DefaultValue("0") int retries,
            @DefaultValue("100ms") Duration retryDelay,
            @DefaultValue Process process,
            @DefaultValue Graal graal) {
    }

    /**
     * SSR server run as a child process.
     *
     * @param enabled whether the application starts the SSR server and keeps it running
     * @param command Node executable
     * @param entry   SSR bundle to run
     */
    public record Process(
            @DefaultValue("false") boolean enabled,
            @DefaultValue("node") String command,
            @DefaultValue("build/ssr/main.js") Path entry) {
    }

    /**
     * In-process SSR via GraalJS (requires {@code inertia-ssr-graaljs} on the classpath).
     *
     * @param enabled  whether to render pages in-process with GraalJS instead of Node
     * @param bundle   SSR bundle to load
     * @param poolSize number of pooled GraalJS contexts
     */
    public record Graal(
            @DefaultValue("false") boolean enabled,
            @DefaultValue("classpath:/ssr/ssr-bundle.js") Resource bundle,
            @DefaultValue("2") int poolSize) {
    }
}
