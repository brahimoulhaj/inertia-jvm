---
title: Spring Boot
description: What the starter sets up, and how to change it.
---

```groovy
implementation 'com.azayr.inertia:inertia-spring-boot-starter:%VERSION%'
```

The starter works with Spring Boot 4 and Spring MVC. Everything is configured automatically. Start with the
[quick start](/quick-start/) if you have no frontend yet.

## What it adds

- Return values: `InertiaResponse`, `InertiaRedirect` and `InertiaLocation` from controllers and exception handlers,
  also from asynchronous ones
- [Validation](/validation/) errors of `@Valid` input, sent back to the form
- Protocol handling for redirects by other code, such as Spring Security
- `InertiaPages` for [infinite scroll](/scroll-and-live/) with Spring Data
- [Test helpers](/testing/) for MockMvc

Props are written with the application's Jackson 3 `JsonMapper`, so your Jackson settings and modules apply.

## Replace a part

Declare a bean of one of these types, and the starter uses yours:

| Bean | Role |
| :--- | :--- |
| `RootView` | Renders the HTML document, for example with Thymeleaf |
| `AssetProvider` | Asset tags and the asset version |
| `SsrGateway` | Renders pages on the server |
| `JsonCodec` | Writes props as JSON |
| `InertiaEngine` | All of the above |

Properties are listed under [Configuration](/configuration/).

## Behind a reverse proxy

After a deployment, clients are told to load the request's full URL again. It must be the public one:

```properties
server.forward-headers-strategy=framework
```

## Several servers

Errors and flash data are kept in the HTTP session. With more than one server, use sticky sessions or Spring Session.
