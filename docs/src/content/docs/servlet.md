---
title: Servlet
description: Use Inertia in any Jakarta Servlet application.
---

`inertia-servlet` needs no framework, only a Servlet 6 container such as Tomcat 11 or Jetty 12.

```groovy
implementation 'com.azayr.inertia:inertia-servlet:%VERSION%'
implementation 'tools.jackson.core:jackson-databind:3.0.4'
```

## Set up the engine

The engine holds the configuration. Create one for the application:

```java
JsonCodec json = new JacksonCodec(JsonMapper.builder().build());

// null when there is no build, as during development
ViteAssets.ManifestSource manifest = () -> App.class.getResourceAsStream("/static/.vite/manifest.json");

InertiaEngine engine = InertiaEngine.builder(json, new HtmlTemplate(html))
        .assets(new ViteAssets(json, Path.of("vite.hot"), "main.tsx", manifest, null, null))
        .share(request -> Map.of("app", "Acme"))
        .build();
```

`html` is the text of the [root template](/frontend/#root-template), and `App` is a class of yours.

## Register the filter

`InertiaFilter` handles asset versions and redirects by other code. Map it to all paths, in front of
filters that may redirect:

```java
servletContext.addFilter("inertia", new InertiaFilter(engine))
        .addMappingForUrlPatterns(EnumSet.of(DispatcherType.REQUEST, DispatcherType.ASYNC), false, "/*");
```

## Respond

```java
@Override
protected void doGet(HttpServletRequest request, HttpServletResponse response) throws IOException {
    InertiaServlets.send(engine, Inertia.render("Home", Map.of("name", "Ada")), request, response);
}
```

Redirects and locations are sent the same way. Errors and flash data use the HTTP session.
