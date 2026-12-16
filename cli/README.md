# inertia-jvm

Sets up an [Inertia.js](https://inertiajs.com) frontend in a Spring Boot or Ktor project that uses the
[inertia-jvm](https://github.com/brahimoulhaj/inertia-jvm) library.

```bash
npx inertia-jvm init             # React
npx inertia-jvm init --vue
npx inertia-jvm init --svelte
```

Run it in the folder that holds `build.gradle` or `pom.xml`. It adds what is missing: `package.json`, Vite, the client library, the root template, a first page, and skills for AI agents in
`.agents/skills`. Existing files stay as they are.

```bash
npx inertia-jvm skills           # only add or update the skills
```

Options: `--no-install` and `--no-skills`.

[Documentation](https://brahimoulhaj.github.io/inertia-jvm/)
