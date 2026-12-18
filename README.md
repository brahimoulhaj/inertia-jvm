# Inertia for the JVM

[![CI](https://github.com/brahimoulhaj/inertia-jvm/actions/workflows/ci.yml/badge.svg)](https://github.com/brahimoulhaj/inertia-jvm/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)

**[Documentation](https://brahimoulhaj.github.io/inertia-jvm/)**

Server-side adapters for [Inertia.js](https://inertiajs.com) v3 on the JVM. Controllers return React, Vue or
Svelte pages with their props, without a separate REST API.

```java
@Controller
class UserController {

    @GetMapping("/users")
    InertiaResponse index() {
        return Inertia.render("Users/Index", Map.of(
                "users", users.findAll(),
                "stats", Inertia.defer(stats::compute)));
    }

    @PostMapping("/users")
    InertiaRedirect store(@Valid @RequestBody UserForm form) {
        users.create(form);
        return Inertia.redirect("/users").flash("message", "User created");
    }
}
```

| Framework | Module | Status |
| :--- | :--- | :--- |
| Spring Boot 4 (Spring MVC) | `inertia-spring-boot-starter` | Available |
| Any Jakarta Servlet application | `inertia-servlet` | Available |
| [Ktor 3](#ktor) | `inertia-ktor` | Available |
| Others, such as Quarkus, Micronaut or Javalin | [Build on `inertia-core`](#anything-else) | Contributions welcome |

Requires Java 17. The starter is tested with Spring Boot 4.0, 4.1 and 4.2. WebFlux is not supported.

The guide below is written for Spring Boot. Responses, props and shared data work the same in every adapter.

- [Installation](#installation)
- [Responses](#responses)
- [Props](#props)
- [Shared data](#shared-data)
- [Validation](#validation)
- [Error pages](#error-pages)
- [CSRF protection](#csrf-protection)
- [Server-side rendering](#server-side-rendering)
- [Testing](#testing)
- [Configuration](#configuration)
- [Ktor](#ktor)
- [Other frameworks](#other-frameworks)
- [Protocol coverage](#protocol-coverage)

## Installation

### Server

```groovy
implementation 'com.azayr.inertia:inertia-spring-boot-starter:0.5.1'
```

```xml
<dependency>
    <groupId>com.azayr.inertia</groupId>
    <artifactId>inertia-spring-boot-starter</artifactId>
    <version>0.5.1</version>
</dependency>
```

### Frontend

In the folder that holds `build.gradle` or `pom.xml`:

```bash
npx inertia-jvm init             # React
npx inertia-jvm init --vue
npx inertia-jvm init --svelte
```

It adds the root template, Vite, the client library, a first page and [skills for AI agents](cli/skills), and leaves existing files
as they are. The next two sections describe what it sets up.

### Root template

Create `src/main/resources/templates/app.html`. It is plain HTML, so no template engine is needed.

```html
<!DOCTYPE html>
<html lang="en">
<head>
    <meta charset="utf-8">
    <meta name="viewport" content="width=device-width, initial-scale=1">
    {{ inertiaHead }}
    {{ vite }}
</head>
<body>
{{ inertia }}
</body>
</html>
```

| Placeholder | Content |
| :--- | :--- |
| `{{ inertia }}` | The page object and the root element |
| `{{ inertiaHead }}` | Title and meta tags from server-side rendering |
| `{{ vite }}` | Script and style tags |
| Any other name | The value set with `withViewData(name, value)`, HTML-escaped |

To use a template engine instead, declare a `RootView` bean.

### Client

```bash
npm install @inertiajs/react react react-dom
npm install --save-dev @inertiajs/vite @vitejs/plugin-react vite
```

The [`example`](example) folder holds a complete setup. The parts that matter to the server are:

- [`vite.config.ts`](example/vite.config.ts) builds into `src/main/resources/static` with `manifest: true`.
- [`vite/hot-file.ts`](example/vite/hot-file.ts) writes the dev server's URL to `vite.hot`. Copy this file into
  your project. The server reads it on every request, so Vite may start, stop or change port at any time.
- `main.tsx` is the entry module. Set `inertia.vite.entry` if yours has another name.

During development, run Vite and Spring Boot side by side and open the Spring Boot URL.

## Responses

Both `@Controller` and `@RestController` methods may return these, and so may `@ExceptionHandler` methods.

```java
Inertia.render("Users/Show", props);        // a page; props is a Map, a record or any object
Inertia.redirect("/users");                 // a redirect, relative to the context path
Inertia.back();                             // to the previous page, or "/" when unknown
Inertia.location("https://pay.example");    // out of the Inertia app, with a full page visit
```

`render` can be refined:

```java
Inertia.render("Users/Show", props)
        .with("nickname", null)              // a prop that may be null, unlike in Map.of
        .status(404)
        .flash("message", "Hello")
        .withViewData("title", "Users")
        .encryptHistory(true)
        .clearHistory()
        .preserveBigIntegers(true)
        .withoutSsr();
```

Redirects carry data to the next page through the HTTP session:

```java
Inertia.redirect("/users")
        .flash("message", "Saved")
        .error("email", "Already taken")
        .clearHistory()
        .preserveFragment();
```

Redirects made by other code, such as `"redirect:/users"` or Spring Security's login redirect, are adapted to the
protocol too. An Inertia request that ends in an empty `200`, such as from a `void` method of a
`@RestController`, goes back to the previous page.

## Props

Wrap a value to control when it is computed and sent. Behaviours combine freely.

```java
Map.of(
    "users",    users.findAll(),                                   // always computed
    "roles",    Inertia.lazy(roles::findAll),                      // skipped by partial reloads of other props
    "audit",    Inertia.optional(audit::latest),                   // only when a partial reload asks for it
    "now",      Inertia.always(Instant::now),                      // even when a partial reload does not
    "stats",    Inertia.defer(stats::compute),                     // loaded after the page has rendered
    "report",   Inertia.defer(reports::load, "slow").rescue(),     // own request; may fail on its own
    "feed",     Inertia.merge(feed::page).matchOn("id"),           // appended on partial reloads
    "plans",    Inertia.once(plans::all).expiresIn(ofHours(1)),    // remembered by the client
    "comments", Inertia.defer(comments::page).merge().prepend());  // combined
```

Props must be direct properties of the page's props or sit inside nested `Map`s. A record may declare them as
`Prop<T>` components. Elsewhere, such as in a list, they are rejected with an error.

Deferred props and other suppliers run while the response is rendered, after the controller method has returned.
Load lazy JPA associations inside the supplier, or in a service with its own transaction.

### Infinite scroll

```java
"posts", Inertia.scroll(() -> ScrollPage.of(posts.page(page), page, posts.hasMore(page)))
```

With Spring Data:

```java
@GetMapping("/posts")
InertiaResponse index(Pageable pageable) {
    return Inertia.render("Posts", Map.of("posts", InertiaPages.scroll(() -> posts.findAll(pageable))));
}
```

The client receives `posts.data`. For cursors or another shape, use
`Inertia.scroll(value, wrapper, metadata)`.

### Live props

`Inertia.live(orders::latest, "orders", ChannelType.PRIVATE, "OrderUpdated")` tells the client which broadcast
events reload the prop. Broadcasting the events is up to your application.

## Shared data

Every `InertiaSharedProps` bean adds props to every page. A page's own prop wins when names collide.

```java
@Bean
InertiaSharedProps sharedProps(UserService users) {
    return request -> {
        Principal principal = request.unwrap(HttpServletRequest.class).getUserPrincipal();
        return Map.of(
                "app", Map.of("name", "Acme"),
                "auth", Map.of("user", Inertia.lazy(() -> principal == null ? null : users.summary(principal))));
    };
}
```

The server always shares `errors`.

## Validation

When `@Valid` input of an Inertia request is invalid, the user is sent back to the form with the errors, and
`useForm` shows them. Nothing needs to be handled in the controller. Clients sending `Accept: application/json` (such as
`useHttp`) receive a `422` JSON response with `{ message, errors }`; other clients still get a `400`.

[Precognition](https://inertiajs.com/forms#precognition) (live validation) works automatically on `@Valid` controllers—when
validation passes on a Precognition request, the adapter answers `204` (`Precognition-Success: true`) before the method
body runs. Only inject `Precognition` (and `BindingResult`) when you also perform custom checks inside the controller:

```java
@PostMapping("/users")
InertiaRedirect store(@Valid @RequestBody UserForm form, BindingResult result, Precognition precognition) {
    if (precognition.shouldValidate("email") && !result.hasFieldErrors("email") && users.exists(form.email())) {
        result.rejectValue("email", "taken", "Already taken");
    }
    if (result.hasErrors()) {
        return Inertia.back().errors(InertiaErrors.from(result));
    }
    precognition.finish();
    users.create(form);
    return Inertia.redirect("/users").flash("message", "User created");
}
```

Nested fields use dots: `items[0].name` becomes `items.0.name`. Error bags work through the client's `errorBag`
option. To add errors yourself:

```java
@PostMapping("/users")
InertiaRedirect store(@Valid @RequestBody UserForm form, BindingResult result) {
    if (users.exists(form.email())) {
        result.rejectValue("email", "taken", "Already taken");
    }
    if (result.hasErrors()) {
        return Inertia.back().errors(InertiaErrors.from(result));
    }
    // ...
}
```

Inertia sends forms as JSON, so use `@RequestBody`. Forms with files arrive as multipart requests and need
`@ModelAttribute`.

An application's own `@ExceptionHandler` for validation exceptions takes precedence. Spring's
`ResponseEntityExceptionHandler`, which `spring.mvc.problemdetails.enabled` registers, is one.

## Error pages

Exception handlers may render pages, shared data included:

```java
@ControllerAdvice
class ErrorPages {

    @ExceptionHandler(NoResourceFoundException.class)
    InertiaResponse notFound() {
        return Inertia.render("Error", Map.of("status", 404)).status(404);
    }
}
```

## CSRF protection

The client sends the `XSRF-TOKEN` cookie back as a header. Spring Security 7 supports this directly:

```java
http.csrf(csrf -> csrf.spa());
```

## Server-side rendering

```properties
inertia.ssr.enabled=true
```

In development, the Vite dev server renders the pages, given an SSR entry in the Vite plugin:
`inertia({ ssr: 'main.tsx' })`. In production, build the bundle with `vite build --ssr` and run it with Node. The
application can do that itself, which spares a container a process supervisor:

```properties
inertia.ssr.process.enabled=true
inertia.ssr.process.command=/opt/node/bin/node
inertia.ssr.process.entry=/opt/ssr/main.js
```

When rendering fails, the error is logged and the browser renders the page instead.

## Testing

The starter supports `@WebMvcTest` and comes with MockMvc helpers:

```java
mvc.perform(get("/users").with(inertia()))
        .andExpect(page(page -> page
                .component("Users/Index")
                .prop("users.0.name", "Ada")
                .deferred("default", "stats")));

mvc.perform(get("/users").with(partialReload("Users/Index", "stats")))
        .andExpect(page(page -> page.hasProp("stats").missingProp("users")));
```

They are static methods of `com.azayr.inertia.spring.test.InertiaMockMvc`. Set `inertia.vite.enabled=false` in
tests, so that they run without a frontend build.

## Configuration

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
| `inertia.live.sse.enabled` | `false` | Register `InertiaSseBroker` and expose `GET /_inertia/sse/{channel}` for live props |
| `inertia.live.sse.path` | `/_inertia/sse` | Base path of the SSE live-props stream endpoint |
| `inertia.live.sse.timeout` | `0s` | SSE emitter timeout (`0s` = no timeout) |
| `inertia.devtools.enabled` | `false` | Enable Inertia DevTools recording and `/_inertia/devtools/entries` Read API (dev only) |
| `inertia.devtools.max-entries-per-tab` | `50` | Maximum DevTools entries kept per browser tab |
| `inertia.devtools.ttl` | `30m` | How long DevTools entries are retained |

Behind a reverse proxy, set `server.forward-headers-strategy`. After a deployment, clients are told to reload the
request's full URL, which must be the public one.

Every part can be replaced by declaring a bean: `JsonCodec`, `AssetProvider`, `SsrGateway`, `RootView` or
`InertiaEngine`.

## Ktor

```kotlin
implementation("com.azayr.inertia:inertia-ktor:0.5.1")
```

```kotlin
fun Application.module() {
    install(ContentNegotiation) { json() }   // to receive forms
    install(Sessions) { inertia() }          // carries errors and flash data across redirects
    install(InertiaPlugin) {
        share { call -> mapOf("app" to mapOf("name" to "Acme")) }
    }

    routing {
        staticResources("/", "static")

        get("/users") {
            call.respond(
                Inertia.render(
                    "Users/Index",
                    mapOf(
                        "users" to users.all(),
                        "stats" to Inertia.defer(suspending { stats.compute() }),
                    ),
                ),
            )
        }
        post("/users") {
            val form = call.receive<UserForm>()
            if (users.exists(form.email)) {
                return@post call.respond(Inertia.back().error("email", "Already taken"))
            }
            users.create(form)
            call.respond(Inertia.redirect("/users").flash("message", "User created"))
        }
    }
}
```

The [root template](#root-template) and the [client](#client) are set up as for Spring Boot, and
[`example-ktor`](example-ktor) is a complete server. What differs:

- **Props** are written with kotlinx.serialization, so your classes need `@Serializable`. A class of page props
  declares deferred and other special props as `@Contextual val stats: Prop<Int>`. For Jackson 3, add
  `tools.jackson.core:jackson-databind` and set `json = JacksonCodec(mapper)`.
- **Suspending functions** are called in props through `suspending { }`. `share { }` may suspend as it is.
- **Sessions** are kept in memory by default. With several servers, pass a shared `SessionStorage`:
  `inertia(storage)`.
- **Validation** errors are added with `Inertia.back().errors(map)`. Ktor's `RequestValidation` does not say which
  field is invalid.
- **Error pages** are rendered from the `StatusPages` plugin with `call.respond(Inertia.render(...).status(404))`.
- **Redirects** made with `call.respondRedirect` are adapted to the protocol too.

```kotlin
install(InertiaPlugin) {
    rootTemplate = "templates/app.html"
    encryptHistory = true
    vite {
        entry = "main.tsx"
        assetUrl = "https://cdn.example.com"
    }
    ssr {
        except { call -> call.request.path().startsWith("/admin") }
        process(command = "node", entry = Path.of("/opt/ssr/main.js"))   // run the SSR server too
    }
}
```

Behind a reverse proxy, install `XForwardedHeaders`.

## Other frameworks

### Servlet

Add `com.azayr.inertia:inertia-servlet` and `tools.jackson.core:jackson-databind`. Then register `InertiaFilter`
for all paths and answer requests with `InertiaServlets.send`:

```java
JsonCodec json = new JacksonCodec(JsonMapper.builder().build());
InertiaEngine engine = InertiaEngine.builder(json, new HtmlTemplate(html))
        .assets(new ViteAssets(json, Path.of("vite.hot"), "main.tsx", manifest, null, null))
        .share(request -> Map.of("app", "Acme"))
        .build();

InertiaServlets.send(engine, Inertia.render("Home"), request, response);
```

### Anything else

`inertia-core` has no web framework or JSON library dependency. An adapter implements `InertiaRequest`, then

1. calls `engine.intercept(request)` before the controller, and sends the reply if there is one,
2. turns the controller's result into a reply with `engine.respond(result, request)`,
3. passes redirects issued by other code through `engine.redirect(request, status, location)`.

The engine blocks while it evaluates props and calls the SSR server. On an event loop or in a coroutine, run it on
a thread pool for blocking work.

`inertia-servlet` is a small example of one.

## Protocol coverage

This adapter targets **Inertia v3** and was checked with `@inertiajs/react` 3.11.

The features and their names come from the [Inertia documentation](https://inertiajs.com), so what you know from
other adapters applies here. The API follows Java and Kotlin conventions. A ticked item works in every adapter,
unless it names one.

**Responses and assets**

- [x] HTML response on the first visit, JSON on Inertia visits
- [x] Extra data for the root template (`withViewData`)
- [x] Your own template engine for the root template (`RootView`)
- [x] Error pages with the right status and shared data
- [x] Async controllers (Spring Boot) and suspending handlers (Ktor)
- [x] Vite tags for the dev server and the production build
- [x] Asset version from the Vite manifest, with a full reload when it changes
- [x] Custom asset version (Spring Boot, Servlet and Ktor)
- [x] Page object in the root template (`RootView.Context#page` and `{{ page.* }}` in `HtmlTemplate`)
- [x] Custom `id` for the root element (`inertia.root-id` / `rootId`)
- [x] Custom page URL (`InertiaResponse#url` and `urlResolver`)
- [x] Check that the page component exists (`inertia.pages.ensure-exist` / `ensurePagesExist`)

**Redirects**

- [x] `303` after `PUT`, `PATCH`, `DELETE` and `QUERY`, also for redirects made by other code
- [x] External redirects (`Inertia.location`)
- [x] Redirects to a URL with a fragment, and keeping the original fragment
- [x] Back to the previous page, also after an empty `200` response

**Props**

- [x] Partial reloads: `only`, `except`, nested paths and reset
- [x] Lazy, always and optional props
- [x] Deferred props, with groups and rescue
- [x] Merge, prepend and deep merge, with item matching
- [x] Once props, with expiry, custom key and forced refresh
- [x] Infinite scroll, with a helper for Spring Data pages
- [x] Live props on public, private, presence and encrypted channels; your application broadcasts the events
- [x] Helper to send new prop values inside a broadcast event (`Inertia.broadcast`)

**Shared and flash data**

- [x] Shared props, including once props
- [x] Shared prop keys for instant visits
- [x] Option to hide the shared prop keys (`inertia.expose-shared-prop-keys` / `exposeSharedPropKeys`)
- [x] Flash data on pages and redirects, kept when the asset version changes

**Forms and validation**

- [x] Validation errors through the session, with error bags
- [x] First error or all errors per field
- [x] Automatic errors from `@Valid` (Spring Boot)
- [x] Automatic errors from `RequestValidation` in Ktor (`"field: message"` reasons, customizable via `validationErrorParser`)
- [x] Validation errors as a `422` JSON response for `useHttp`
- [x] Precognition (live validation)

**Security and data safety**

- [x] History encryption, for all pages or one page, and clearing the history
- [x] History encryption for one controller or group of routes (`@EncryptHistory` / `inertia.encrypt-history-paths` in Spring Boot, `Route.encryptHistory { }` in Ktor)
- [x] CSRF token cookie (Spring Boot through Spring Security, and Ktor through `csrf { }`)
- [x] Big integers as `BigInt`

**Server-side rendering**

- [x] Rendering with the Node server, or the Vite dev server in development
- [x] Fallback to the browser when rendering fails, or an error if you prefer
- [x] Turning it off for one page or for some paths
- [x] Running the Node server as a child process, with restarts (Spring Boot and Ktor settings)
- [x] Fallback `<head>` content when a page is not rendered on the server
- [x] Head tags managed by the server (`serverHead`)
- [x] Health check of the SSR server, such as a Spring Boot Actuator indicator
- [x] Application event when rendering fails (`InertiaSsrFailureEvent` in Spring Boot, `onError` in core and Ktor)
- [x] Custom headers or retries for SSR requests

**Testing and tooling**

- [x] Request and page assertions for MockMvc (Spring Boot)
- [x] Testing helpers for Ktor and Servlet
- [x] Helpers that reload the page or load its deferred props from an assertion
- [x] Assertions on the flash data of a redirect
- [x] Inertia DevTools (`inertia.devtools.enabled=true` in Spring Boot, `devtools { }` in Ktor)

Features of the client packages, such as `Link`, `useForm`, prefetching, polling, optimistic updates and view
transitions, need nothing from the server and are not listed.

## Development

```bash
./gradlew check                                  # all tests
./gradlew check -PspringBootVersion=4.2.0        # against another Spring Boot version
cd cli && npm test                               # the npx command
cd example && npm install && npm run dev         # example frontend
./gradlew :example:bootRun                       # example server, on http://localhost:8080
./gradlew :example-ktor:run                      # the same with Ktor
```

The documentation site is in [`docs`](docs). It needs Node 22.23.4 or later:

```bash
cd docs && npm install && npm run dev            # on http://localhost:4321/inertia-jvm/
npm run build                                    # also checks links and builds the search index
```

## License

[MIT](LICENSE)
