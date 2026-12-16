---
title: Build an adapter
description: Support another framework on top of inertia-core.
---

`inertia-core` implements the protocol. It has no web framework or JSON library dependency.

```groovy
implementation 'com.azayr.inertia:inertia-core:%VERSION%'
```

An adapter translates between the framework and the engine. `inertia-servlet` is a
[small example](https://github.com/brahimoulhaj/inertia-jvm/tree/main/inertia-servlet/src/main/java/com/azayr/inertia/servlet)
of one.

## 1. Describe the request

Implement `InertiaRequest`:

| Method | Returns |
| :--- | :--- |
| `method()` | The HTTP method, in upper case |
| `header(name)` | The first value of a header, or `null` |
| `url()` | Path and query, with the context path |
| `fullUrl()` | The absolute URL |
| `contextPath()` | Where the application is mounted, empty by default |
| `session()` | Storage that survives a redirect |
| `unwrap(type)` | The framework's own request, for shared props |

`InertiaSession` has `get`, `put` and `remove`. Back it with the framework's session.

## 2. Call the engine

1. Before the controller, call `engine.intercept(request)`. If it returns a reply, send it and stop.
2. Turn the controller's result into a reply with `engine.respond(result, request)`.
3. Pass redirects by other code through `engine.redirect(request, status, location)`.

## 3. Write the reply

An `InertiaReply` has a status, headers and a body to write as UTF-8. Add its `Vary` header to existing values instead of
replacing them.

:::caution[Event loops]
The engine blocks while it evaluates props and calls the SSR server. On an event loop or in a coroutine, run it on a
thread pool for blocking work.
:::

Contributions are welcome. If you build an adapter,
[open an issue](https://github.com/brahimoulhaj/inertia-jvm/issues) to have it listed or included.
