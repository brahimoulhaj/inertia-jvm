---
title: Testing
description: Check which page a controller returns, and with which props.
---

The helpers on this page are for Spring Boot. There are none for Ktor and Servlet yet, see
[below](#ktor).

## MockMvc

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

Send the `X-Inertia` header and read the JSON:

```kotlin
@Test
fun listsUsers() = testApplication {
    application { module() }

    val response = client.get("/users") { header("X-Inertia", "true") }

    val page = Json.parseToJsonElement(response.bodyAsText()).jsonObject
    assertEquals("Users/Index", page["component"]?.jsonPrimitive?.content)
}
```

Set `vite { enabled = false }` in tests. With a built frontend, the adapter answers `409` to a request that does not send
the current asset version.
