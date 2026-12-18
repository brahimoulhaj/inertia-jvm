---
title: Configuration
description: All settings for Spring Boot and Ktor.
---

## Spring Boot

Set these in `application.properties` or `application.yaml`.

| Property | Default | |
| :--- | :--- | :--- |
| `inertia.root-template` | `classpath:/templates/app.html` | HTML document of full page loads |
| `inertia.root-id` | `app` | HTML `id` of the root element and `data-page` script |
| `inertia.encrypt-history` | `false` | Encrypt page data in the browser history |
| `inertia.encrypt-history-paths` | | Path patterns whose pages encrypt history, such as `/billing/**` |
| `inertia.preserve-big-integers` | `false` | Send integers JavaScript cannot represent as `BigInt` |
| `inertia.all-errors` | `false` | Send all messages of a field as an array, not just the first |
| `inertia.expose-shared-prop-keys` | `true` | Include `sharedProps` keys in the page object |
| `inertia.pages.ensure-exist` | `false` | Verify each page component exists (on disk, or in the Vite manifest inside a packaged JAR) |
| `inertia.pages.paths` | `src/main/frontend/Pages` | Directories searched for page components |
| `inertia.pages.extensions` | `.tsx,.ts,.jsx,.js,.vue,.svelte` | File extensions accepted for page components |
| `inertia.vite.enabled` | `true` | Add tags for Vite assets |
| `inertia.vite.entry` | `main.tsx` | Entry module, relative to the Vite root |
| `inertia.vite.hot-file` | `vite.hot` | File that holds the dev server's URL |
| `inertia.vite.manifest` | `classpath:/static/.vite/manifest.json` | Build manifest; its hash is the asset version |
| `inertia.vite.asset-url` | context path | Base URL of built assets, such as a CDN |
| `inertia.vite.react-refresh` | by entry extension | Set up React Fast Refresh |
| `inertia.ssr.enabled` | `false` | Render full page loads on the server |
| `inertia.ssr.url` | `http://127.0.0.1:13714/render` | SSR server |
| `inertia.ssr.health-url` | `/health` next to `url` | Health endpoint checked by Actuator |
| `inertia.ssr.timeout` | `3s` | |
| `inertia.ssr.except` | | Path patterns to leave to the browser, such as `/admin/**` |
| `inertia.ssr.throw-on-error` | `false` | Fail the request when rendering fails |
| `inertia.ssr.fallback-head` | | Fallback `{{ inertiaHead }}` HTML when SSR is skipped or fails |
| `inertia.ssr.headers.*` | | Extra HTTP headers sent with SSR requests |
| `inertia.ssr.retries` | `0` | Retries on transient SSR failures |
| `inertia.ssr.retry-delay` | `100ms` | Delay between SSR retries |
| `inertia.ssr.process.enabled` | `false` | Run the SSR server as a child process |
| `inertia.ssr.process.command` | `node` | |
| `inertia.ssr.process.entry` | `build/ssr/main.js` | |
| `inertia.ssr.graal.enabled` | `false` | Render pages in-process on the JVM with `inertia-ssr-graaljs` |
| `inertia.ssr.graal.bundle` | `classpath:/ssr/ssr-bundle.js` | Self-contained GraalJS SSR bundle |
| `inertia.ssr.graal.pool-size` | `2` | Number of pooled GraalJS contexts |
| `inertia.live.sse.enabled` | `false` | Register `InertiaSseBroker` and expose the SSE live-props stream endpoint |
| `inertia.live.sse.path` | `/_inertia/sse` | Base path for the SSE stream endpoint (`/{channel}`) |
| `inertia.live.sse.timeout` | `0s` | SSE emitter timeout (`0s` = no timeout) |
| `inertia.devtools.enabled` | `false` | Enable Inertia DevTools recording and Read API (dev only) |
| `inertia.devtools.max-entries-per-tab` | `50` | Maximum DevTools entries kept per browser tab |
| `inertia.devtools.ttl` | `30m` | How long DevTools entries are retained |

## Ktor

Set these in `install(InertiaPlugin) { }`.

| Setting | Default | |
| :--- | :--- | :--- |
| `json` | `KotlinxCodec()` | Writes props as JSON |
| `rootTemplate` | `templates/app.html` | Classpath resource of the HTML document |
| `rootId` | `app` | HTML `id` of the root element and `data-page` script |
| `rootView` | | Renders the document with a template engine instead |
| `assets` | `ViteAssets` | Replaces the default `AssetProvider` |
| `version` | | Custom asset version supplier (e.g. `{ "v1" }`) |
| `encryptHistory` | `false` | Encrypt page data in the browser history |
| `preserveBigIntegers` | `false` | Send integers JavaScript cannot represent as `BigInt` |
| `allErrors` | `false` | Send all messages of a field as an array, not just the first |
| `exposeSharedPropKeys` | `true` | Include `sharedProps` keys in the page object |
| `urlResolver` | | Customizes the `url` field of every rendered page |
| `pages { }` | | Verifies that rendered page components exist |
| `devtools { }` | | Enables Inertia DevTools recording and Read API (dev only) |
| `csrf { }` | | Enables `XSRF-TOKEN` double-submit CSRF cookie protection |
| `validationErrorParser` | `"field: msg"` | Parses Ktor `RequestValidation` reasons into `(field, message)` |
| `share { call -> }` | | Adds [props to every page](/shared-data/) |

In `vite { }`:

| Setting | Default | |
| :--- | :--- | :--- |
| `enabled` | `true` | Add tags for Vite assets |
| `entry` | `main.tsx` | Entry module, relative to the Vite root |
| `hotFile` | `vite.hot` | File that holds the dev server's URL |
| `manifest` | `static/.vite/manifest.json` | Classpath resource of the build manifest |
| `assetUrl` | root path | Base URL of built assets, such as a CDN |
| `reactRefresh` | by entry extension | Set up React Fast Refresh |

In `ssr { }`, which also turns [server-side rendering](/ssr/) on:

| Setting | Default | |
| :--- | :--- | :--- |
| `url` | `http://127.0.0.1:13714/render` | SSR server |
| `timeout` | `3.seconds` | |
| `throwOnError` | `false` | Fail the request when rendering fails |
| `except { call -> }` | | Calls to leave to the browser |
| `process(command, entry)` | | Run the SSR server as a child process |
| `gateway` | `HttpSsrGateway` | Custom `SsrGateway`, such as `GraalSsrGateway` |
