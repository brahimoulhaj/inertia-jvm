/** The released version shown in the installation snippets. Update it after each release. */
export const VERSION = '0.5.1'

export const REPOSITORY = 'https://github.com/brahimoulhaj/inertia-jvm'
export const SITE = 'https://brahimoulhaj.github.io'
export const ROOT_BASE = '/inertia-jvm'

/**
 * Available documentation versions, ordered with the default choice first.
 * `slug: ''` serves at `/inertia-jvm/`; non-empty slugs serve at `/inertia-jvm/<slug>/`.
 */
export const DOCS_VERSIONS = [
    { id: '0.x', label: '0.x', slug: '', default: true },
    { id: 'main', label: 'main', slug: 'main' },
]

/** The version currently being built (`0.x` by default, or `main`). */
export const DOCS_VERSION =
    DOCS_VERSIONS.find((v) => v.id === process.env.DOCS_VERSION) ?? DOCS_VERSIONS[0]

/** Base path for the current build, e.g. `/inertia-jvm` or `/inertia-jvm/main`. */
export const BASE = DOCS_VERSION.slug ? `${ROOT_BASE}/${DOCS_VERSION.slug}` : ROOT_BASE

/** Extracts the version-independent path from a URL pathname, stripping any version slug prefix. */
export function relativeDocPath(pathname = '/') {
    let path = pathname.startsWith(ROOT_BASE) ? pathname.slice(ROOT_BASE.length) || '/' : pathname
    const slugs = DOCS_VERSIONS.map((v) => v.slug).filter(Boolean)
    let stripped = true
    while (stripped) {
        stripped = false
        for (const slug of slugs) {
            const prefix = `/${slug}`
            if (path === prefix || path === `${prefix}/`) {
                path = '/'
                stripped = true
            } else if (path.startsWith(`${prefix}/`)) {
                path = path.slice(prefix.length)
                stripped = true
            }
        }
    }
    return path || '/'
}

/** Builds the path for a given documentation version and version-relative route. */
export function versionHref(version, relativePath = '/') {
    const clean = relativePath.startsWith('/') ? relativePath : `/${relativePath}`
    return version.slug ? `${ROOT_BASE}/${version.slug}${clean}` : `${ROOT_BASE}${clean}`
}
