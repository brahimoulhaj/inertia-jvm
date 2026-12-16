---
title: Configuration
description: All settings for Spring Boot and Ktor.
---

## Spring Boot

Set these in `application.properties` or `application.yaml`.

| Property | Default | |
| :--- | :--- | :--- |
| `inertia.root-template` | `classpath:/templates/app.html` | HTML document of full page loads |
| `inertia.encrypt-history` | `false` | Encrypt page data in the browser history |
| `inertia.preserve-big-integers` | `false` | Send integers JavaScript cannot represent as `BigInt` |
| `inertia.all-errors` | `false` | Send all messages of a field as an array, not just the first |
| `inertia.vite.enabled` | `true` | Add tags for Vite assets |
| `inertia.vite.entry` | `main.tsx` | Entry module, relative to the Vite root |
| `inertia.vite.hot-file` | `vite.hot` | File that holds the dev server's URL |
| `inertia.vite.manifest` | `classpath:/static/.vite/manifest.json` | Build manifest; its hash is the asset version |
| `inertia.vite.asset-url` | context path | Base URL of built assets, such as a CDN |
| `inertia.vite.react-refresh` | by entry extension | Set up React Fast Refresh |
| `inertia.ssr.enabled` | `false` | Render full page loads on the server |
| `inertia.ssr.url` | `http://127.0.0.1:13714/render` | SSR server |
| `inertia.ssr.timeout` | `3s` | |
| `inertia.ssr.except` | | Path patterns to leave to the browser, such as `/admin/**` |
| `inertia.ssr.throw-on-error` | `false` | Fail the request when rendering fails |
| `inertia.ssr.process.enabled` | `false` | Run the SSR server as a child process |
| `inertia.ssr.process.command` | `node` | |
| `inertia.ssr.process.entry` | `build/ssr/main.js` | |
| `inertia.ssr.graal.enabled` | `false` | Render pages in-process on the JVM with `inertia-ssr-graaljs` |
| `inertia.ssr.graal.bundle` | `classpath:/ssr/ssr-bundle.js` | Self-contained GraalJS SSR bundle |
| `inertia.ssr.graal.pool-size` | `2` | Number of pooled GraalJS contexts |

## Ktor

Set these in `install(InertiaPlugin) { }`.

| Setting | Default | |
| :--- | :--- | :--- |
| `json` | `KotlinxCodec()` | Writes props as JSON |
| `rootTemplate` | `templates/app.html` | Classpath resource of the HTML document |
| `rootView` | | Renders the document with a template engine instead |
| `encryptHistory` | `false` | Encrypt page data in the browser history |
| `preserveBigIntegers` | `false` | Send integers JavaScript cannot represent as `BigInt` |
| `allErrors` | `false` | Send all messages of a field as an array, not just the first |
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
