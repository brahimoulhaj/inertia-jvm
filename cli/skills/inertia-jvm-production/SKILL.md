---
name: inertia-jvm-production
description: Production builds of an inertia-jvm (com.azayr.inertia) application. Use when packaging it, writing its Dockerfile or CI build, turning on server-side rendering (SSR), or when a deployed page is blank, unstyled or reloads in full.
---

# Ship an inertia-jvm application

The server finds the frontend through the Vite manifest on its classpath. So the frontend is built before the
application is packaged.

## Build

1. `npm ci && npm run build` writes to `src/main/resources/static`.
2. Package the application as usual, such as `./gradlew bootJar`.
3. Check the artifact: it contains `static/.vite/manifest.json`. Done when the packaged application, started in a folder
   without `vite.hot`, serves a page whose script URLs answer `200`.

In a Dockerfile, these are a Node stage, a JDK stage that copies the first one's output, and a JRE stage. Without SSR,
the last stage needs no Node.

## Server-side rendering

SSR needs a second bundle and Node at runtime. Read https://brahimoulhaj.github.io/inertia-jvm/ssr.md before changing
`vite.config.ts`: both builds share that file, and each needs its own output folder. Then:

- Build with `vite build && vite build --ssr`.
- Ship `node_modules` with the production dependencies next to the SSR bundle, because it imports the client library from there.
- Let the application run Node: `inertia.ssr.process.enabled=true`, or `ssr { process(…) }` in Ktor.
- Read `window`, `document` and `localStorage` in effects and event handlers. Node does not have them.

A failed render is logged and the browser renders the page instead, so a working page proves nothing. Done when the
HTML from `curl` has the page's text inside `<div id="app">`.

## When a deployed page is wrong

| Symptom | Cause |
| :--- | :--- |
| `500` that names the hot file and the manifest | The frontend was not built before packaging |
| Scripts point to `localhost:5173` | A `vite.hot` file was shipped. Add it to `.dockerignore`. |
| Navigation loads the page in full once after a deployment | Intended: the asset version changed |
| It does so every time, or goes to an internal host | Set `server.forward-headers-strategy`, or install `XForwardedHeaders` in Ktor |
| Errors and flash data get lost with several servers | Share the session between them |
