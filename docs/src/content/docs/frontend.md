---
title: Root template and Vite
description: The HTML document around your pages, and how the server finds the frontend.
---

## Root template

`src/main/resources/templates/app.html` is plain HTML with placeholders.

| Placeholder | Content |
| :--- | :--- |
| `{{ inertia }}` | The page object and the root element |
| `{{ inertiaHead }}` | Title and meta tags from [server-side rendering](/ssr/) |
| `{{ vite }}` | Script and style tags |
| Any other name | The value set with `withViewData(name, value)`, HTML-escaped |

View data is for the document only. It does not reach the page component:

```java
return Inertia.render("Post", props).withViewData("description", post.summary());
```

```html
<meta name="description" content="{{ description }}">
```

To use Thymeleaf or another template engine instead, provide a `RootView`: a bean in Spring Boot, or the `rootView`
setting in Ktor.

## Development

While Vite's dev server runs, the [hot file plugin](/manual-setup/) keeps its URL in `vite.hot`. The server reads
the file on every request. You can start and stop Vite at any time, and it may pick another port.

The file is looked up in the server's working directory. Set the path when the two differ, such as in a multi-module
build:

```properties
inertia.vite.hot-file=../vite.hot
```

## Production

`vite build` writes hashed files and a manifest to `src/main/resources/static`. The server reads the manifest from the
classpath and adds the tags for your entry module, its styles and its preloads.

Build the frontend before you package the application. With Gradle, you can make that a step of the build:

```groovy title="build.gradle"
def frontend = tasks.register('frontend', Exec) {
    commandLine 'npx', 'vite', 'build'
    inputs.files 'package-lock.json', 'vite.config.ts'
    inputs.dir 'src/main/frontend'
    outputs.dir 'src/main/resources/static'
}

tasks.named('processResources') {
    dependsOn frontend
}
```

To serve the assets from a CDN, set `inertia.vite.asset-url`, or `assetUrl` in Ktor.

## Vue and Svelte

The server does not know which library renders the pages. `npx inertia-jvm init --vue` and `--svelte`
[set up the frontend](/quick-start/#frontend) for either.

Their entry module is `main.ts`, while the server expects `main.tsx`. Name it in Spring Boot:

```properties title="application.properties"
inertia.vite.entry=main.ts
```

Or in Ktor:

```kotlin
install(InertiaPlugin) {
    vite { entry = "main.ts" }
}
```

## No frontend found

When neither the hot file nor the manifest exists, a full page load fails with a message that names both. Start Vite, or
run `vite build`. Tests can turn asset tags off with `inertia.vite.enabled=false`.
