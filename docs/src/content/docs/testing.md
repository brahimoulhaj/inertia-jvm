---
title: Testing
description: Check which page a controller returns, and with which props.
---

Request and page assertion helpers are included for Spring Boot (`InertiaMockMvc`), Ktor (`assertInertia`), and Servlet
(`InertiaServletTest`).

## MockMvc (Spring Boot)

The starter supports `@WebMvcTest`. The helpers are static methods of
`com.azayr.inertia.spring.test.InertiaMockMvc`.

```java
@WebMvcTest(controllers = UserController.class, properties = "inertia.vite.enabled=false")
class UserControllerTest {

    @Autowired
    MockMvc mvc;

    @Test
    void listsUsers() throws Exception {
        mvc.perform(get("/users").with(inertia()))
                .andExpect(page(page -> page
                        .component("Users/Index")
                        .count("users", 2)
                        .prop("users.0.name", "Ada")
                        .deferred("default", "stats")));
    }
}
```

`inertia.vite.enabled=false` lets tests run without a frontend build.

Without `.with(inertia())`, the request is a first visit. `page` then reads the page object from the HTML.

## Deferred and optional props

Ask for them with a partial reload, as the client does:

```java
mvc.perform(get("/users").with(partialReload("Users/Index", "stats")))
        .andExpect(page(page -> page.hasProp("stats").missingProp("users")));
```

Or reload and load deferred props directly from a page assertion by passing `MockMvc`:

```java
MvcResult result = mvc.perform(get("/users").with(inertia())).andReturn();
page(mvc, result)
        .component("Users/Index")
        .missingProp("stats")
        .loadDeferredProps(deferred -> deferred.prop("stats", 42).missingProp("users"))
        .reloadOnly(List.of("users"), reloaded -> reloaded.hasProp("users"));
```

## Redirect flash data

Check flash values directly on a redirect response without performing a second request:

```java
mvc.perform(post("/users").with(inertia()))
        .andExpect(status().isFound())
        .andExpect(flash("message", "User created"));
```

Use `noFlash()` to assert that no flash data was stored.

## Precognition

Simulate live validation with `precognition(fields...)`:

```java
mvc.perform(post("/users").with(precognition("email"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"bad\"}"))
        .andExpect(status().isUnprocessableContent())
        .andExpect(header().string("Precognition", "true"));
```

## Assertions

| Method | Checks |
| :--- | :--- |
| `component(name)` | The page component |
| `url(url)` | The page's URL |
| `prop(path, value)` | The value at a path such as `users.0.name` |
| `hasProp(path)`, `missingProp(path)` | Whether the prop was sent |
| `count(path, size)` | The size of an array |
| `error(field, message)`, `noErrors()` | Validation errors |
| `flash(key, value)` | Flash data of the page |
| `deferred(group, props...)` | The props the client will load later |
| `json()` | Returns the page object, for anything else |

## Ktor

Use `inertia()`, `partialReload(...)`, `precognition(...)`, and `assertInertia(client)` from `com.azayr.inertia.ktor`:

```kotlin
@Test
fun listsUsers() = testApplication {
    application { module() }

    val response = client.get("/users") { inertia() }
    response.assertInertia(client) {
        component("Users/Index")
        prop("users.0.name", "Ada")
        missingProp("stats")
        loadDeferredProps {
            prop("stats", 42)
        }
    }
}
```

Set `vite { enabled = false }` in tests. With a built frontend, the adapter answers `409` to a request that does not send
the current asset version.

## Servlet

Use `InertiaServletTest` from `com.azayr.inertia.servlet.test` with `java.net.http.HttpClient`:

```java
HttpResponse<String> response = http.send(
        InertiaServletTest.inertia(HttpRequest.newBuilder(uri), "v1").GET().build(),
        HttpResponse.BodyHandlers.ofString());

InertiaServletTest.page(http, response, json)
        .component("Users/Index")
        .prop("users.0.name", "Ada")
        .loadDeferredProps(deferred -> deferred.hasProp("stats"));
```
