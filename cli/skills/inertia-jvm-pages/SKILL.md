---
name: inertia-jvm-pages
description: Inertia pages returned by Spring Boot or Ktor controllers through inertia-jvm (com.azayr.inertia). Use when adding or changing a page, its props, data shared with all pages, or an error page, and when a page shows stale or missing props.
---

# Inertia pages on the JVM

A page is a pair: a controller that names a component and passes its props, and the component that receives them. The
controller is the page's only data source, so page data travels as props instead of through a JSON endpoint.

## Add or change a page

1. Write the controller. `Inertia.render("Users/Index", props)` names `src/main/frontend/Pages/Users/Index`, with
   the extension of the project's client library: `.tsx`, `.vue` or `.svelte`.

   Spring Boot:

   ```java
   @GetMapping("/users")
   InertiaResponse index() {
       return Inertia.render("Users/Index", Map.of(
               "users", users.summaries(),
               "stats", Inertia.defer(stats::compute)));
   }
   ```

   Ktor:

   ```kotlin
   get("/users") {
       call.respond(Inertia.render("Users/Index", mapOf(
           "users" to users.summaries(),
           "stats" to Inertia.defer(suspending { stats.compute() }),
       )))
   }
   ```

2. Write the component with the same prop names, and in React a default export. Type a deferred or optional prop as optional
   (`stats?:`), since the first render comes without it, and wrap its use in `<Deferred data="stats">` with a fallback.
3. Link to it with `<Link href="/users">`. Plain `<a>` is for downloads and other responses that are not pages.
4. Check the page object, not only that the code compiles. With the server running, `curl -s localhost:8080/users` has it
   in `<script data-page="app">`. Done when `component` and every prop the component reads are there, apart from the
   names under `deferredProps`.

## Choose how a prop is sent

| The value is | Use |
| :--- | :--- |
| cheap | the plain value |
| not needed by every partial reload | `Inertia.lazy` |
| slow, and the page is useful before it arrives | `Inertia.defer`, with a group name per slow source |
| needed only after a user action | `Inertia.optional`, loaded with `router.reload({ only: ['x'] })` |
| the same for a long time | `Inertia.once(…).expiresIn(…)` |
| a list that grows while scrolling | `Inertia.scroll`, with `<InfiniteScroll data="x">` |
| updated in real time from the server | `Inertia.live(…, "channel", ChannelType.PUBLIC, "Event")` |

## Live props with SSE

Inertia v3 live props are transport-agnostic. For zero-dependency real-time updates in Spring Boot, use SSE:

1. Wrap the prop in `Inertia.live(supplier, "articles", Prop.ChannelType.PUBLIC, "ArticlePublished")`.
2. Add a `LiveSseBroker` (`ConcurrentHashMap<String, CopyOnWriteArrayList<SseEmitter>>`) and a `GET /sse/{channel}`
   endpoint returning `SseEmitter` (`produces = MediaType.TEXT_EVENT_STREAM_VALUE`).
3. On writes, broadcast the new prop value with `Inertia.broadcast("ArticlePublished").prop("totalCount", value).toMap()`
   via `SseEmitter.event().name("ArticlePublished").data(payload)` (updates clients directly with no extra HTTP reload).
4. Wire `EventSource` in `main.tsx`: `createInertiaApp({ live: { subscribe(channel, event, cb) { ... } } })`.
   For STOMP/WebSockets, implement `subscribeToChannel(channel, cb)` instead (`Inertia.broadcast(event)` sets
   `__inertia.event` automatically).

## Rules that the compiler does not check

- Every prop is readable in the browser. Pass a record or DTO made for the page, not an entity.
- Special props (`Prop<T>`) sit directly in the page's props or in nested maps. Inside a list they are rejected.
- `Map.of` rejects `null`. Add a nullable prop with `.with("name", value)`.
- Suppliers run after the controller method has returned, when its transaction is closed. Load lazy JPA associations
  inside the supplier.
- Ktor: prop classes need `@Serializable`, and a `Prop<T>` member needs `@Contextual`.
- Props for every page, such as the signed-in user, come from an `InertiaSharedProps` bean, or `share { }` in Ktor.
- During development, open the server's URL. Vite's URL serves assets only.

## Details

Fetch the page you need:

- Merging, once props, rescue: https://brahimoulhaj.github.io/inertia-jvm/props.md
- Infinite scroll with Spring Data, live props: https://brahimoulhaj.github.io/inertia-jvm/scroll-and-live.md
- Shared data: https://brahimoulhaj.github.io/inertia-jvm/shared-data.md
- Error pages: https://brahimoulhaj.github.io/inertia-jvm/error-pages.md
- Tests of pages: https://brahimoulhaj.github.io/inertia-jvm/testing.md
