---
title: Introduction
description: What inertia-jvm does, what you need, and which module to pick.
---

[Inertia.js](https://inertiajs.com) lets a server-side application use React, Vue or Svelte pages as its views. A
controller names a page component and passes its props. The browser gets a single-page application, and you do not
write an API or a client-side router for it.

Inertia has two halves. The client half is the official `@inertiajs/react`, `vue3` or `svelte` package. The server half
is an adapter for your web framework. **inertia-jvm is the server half for the JVM.**

```java
@GetMapping("/users")
InertiaResponse index() {
    return Inertia.render("Users", Map.of("users", users.findAll()));
}
```

## Modules

All modules are on Maven Central under the group `com.azayr.inertia`.

| Framework | Module |
| :--- | :--- |
| [Spring Boot 4](/spring-boot/), with Spring MVC | `inertia-spring-boot-starter` |
| [Ktor 3](/ktor/) | `inertia-ktor` |
| [Any Jakarta Servlet application](/servlet/) | `inertia-servlet` |
| [Other frameworks](/custom-adapter/), such as Quarkus, Micronaut or Javalin | `inertia-core`, to build on |

## Requirements

- Java 17 or later
- Spring Boot 4.0, 4.1 or 4.2, or Ktor 3. WebFlux is not supported.
- An Inertia v3 client. The adapter is checked with `@inertiajs/react` 3.11.
- Node.js, to build the frontend

## About these docs

They cover the server. The client side, such as `Link`, `useForm`, layouts and prefetching, works as described in the
[Inertia documentation](https://inertiajs.com).

Examples use Java with Spring Boot, or Kotlin with Ktor. `Inertia.render`, redirects and props are the same in both. Client
examples come in React, Vue and Svelte.
