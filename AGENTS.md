# Agent Guidelines

## Keep Documentation in Sync

Whenever you add, change, or remove behavior in the **CLI** (`cli/`) or any **framework/core module** (`inertia-core/`, `inertia-spring-boot-starter/`, `inertia-ktor/`, `inertia-servlet/`, `inertia-ssr-graaljs/`), you **must** update the documentation in the same change:

- Update the relevant pages in `docs/src/content/docs/` (for example, `quick-start.mdx`, `manual-setup.mdx`, `spring-boot.md`, `ktor.md`, `servlet.md`, `configuration.md`, `coverage.mdx`, or the corresponding guide).
- Update `README.md` if the feature list, installation instructions, or supported coverage changed.
- Do this regardless of which branch you are working on — whether on `main` or on a specific release/version branch:
  - Changes pushed to `main` are published to the `main` documentation (`/inertia-jvm/main/`).
  - Changes tagged with `v0.*` are published to the default `0.x` documentation (`/inertia-jvm/`).
- When preparing a release, also update `VERSION` in `docs/src/site.mjs` (alongside `README.md` and `LIBRARY_VERSION` in `cli/cli.js`, as noted in `RELEASING.md`).
- After updating docs, verify the build and links with `npm --prefix docs run build` (or `npm --prefix docs run build:versions` to verify both `0.x` and `main`).
