---
title: Ktor
description: The plugin, its settings, and what differs from Spring Boot.
---

```kotlin
implementation("com.azayr.inertia:inertia-ktor:%VERSION%")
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
                Inertia.render("Users/Index", mapOf(
                    "users" to users.all(),
                    "stats" to Inertia.defer(suspending { stats.compute() }),
                )),
            )
        }
    }
}
```

## Props

Props are written with kotlinx.serialization, so your classes need `@Serializable`. A class of page props declares
deferred and other special props as `@Contextual`:

```kotlin
@Serializable
class Dashboard(val name: String, @Contextual val stats: Prop<Int>)
```

To use Jackson 3 instead, add `tools.jackson.core:jackson-databind` and set the codec:

```kotlin
install(InertiaPlugin) {
    json = JacksonCodec(JsonMapper.builder().findAndAddModules().build())
}
```

## Suspending functions

Prop suppliers are ordinary functions. Wrap a block in `suspending { }` to call suspending functions in it. The block of
`share { }` may suspend as it is.

## Sessions

`inertia()` registers a session of its own, next to yours. It is kept in memory by default. With several servers, pass a
shared `SessionStorage`:

```kotlin
install(Sessions) {
    cookie<UserSession>("user")
    inertia(storage)
}
```

## Settings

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
        process(command = "node", entry = Path.of("/opt/ssr/main.js"))
    }
}
```

All of them are listed under [Configuration](/configuration/#ktor).

Behind a reverse proxy, install `XForwardedHeaders`, so that clients are sent to the public URL after a deployment.

## Differences from Spring Boot

- [Validation](/validation/) errors are added by hand.
- There is no [CSRF token cookie](/security/).
- There are no [test helpers](/testing/#ktor) yet.
- The asset version always comes from the Vite manifest.
