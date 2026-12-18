import { unified } from '@astrojs/markdown-remark'
import starlight from '@astrojs/starlight'
import { defineConfig } from 'astro/config'
import remarkDocs from './src/remark-docs.mjs'
import { BASE, REPOSITORY, SITE } from './src/site.mjs'

export default defineConfig({
    site: SITE,
    base: BASE,
    trailingSlash: 'always',
    markdown: { processor: unified({ remarkPlugins: [remarkDocs] }) },
    integrations: [
        starlight({
            title: 'InertiaJVM',
            description: 'Inertia.js v3 adapters for Spring Boot, Ktor and Jakarta Servlet.',
            favicon: '/favicon.svg',
            social: [{ icon: 'github', label: 'GitHub', href: REPOSITORY }],
            editLink: { baseUrl: `${REPOSITORY}/edit/main/docs/` },
            tableOfContents: { minHeadingLevel: 2, maxHeadingLevel: 3 },
            customCss: ['./src/styles/theme.css'],
            expressiveCode: {
                themes: ['vesper', 'github-light'],
                styleOverrides: {
                    borderRadius: '0',
                    borderColor: 'var(--line)',
                    codeBackground: 'var(--surface)',
                    codeFontFamily: 'var(--sl-font-mono)',
                    codeFontSize: '0.8125rem',
                    codeLineHeight: '1.7',
                    frames: {
                        shadowColor: 'transparent',
                        editorBackground: 'var(--surface)',
                        terminalBackground: 'var(--surface)',
                        editorTabBarBackground: 'transparent',
                        editorActiveTabBackground: 'var(--surface)',
                        editorActiveTabIndicatorTopColor: 'transparent',
                        editorActiveTabIndicatorBottomColor: 'var(--ice)',
                        editorTabBarBorderBottomColor: 'var(--line)',
                        terminalTitlebarBackground: 'transparent',
                        terminalTitlebarBorderBottomColor: 'var(--line)',
                    },
                },
            },
            components: {
                Header: './src/components/Header.astro',
                Hero: './src/components/Landing.astro',
                PageTitle: './src/components/PageTitle.astro',
                SiteTitle: './src/components/SiteTitle.astro',
                TableOfContents: './src/components/TableOfContents.astro',
                ThemeSelect: './src/components/ThemeToggle.astro',
            },
            sidebar: [
                {
                    label: 'Start here',
                    items: ['introduction', 'quick-start', 'how-it-works', 'frontend', 'manual-setup'],
                },
                {
                    label: 'Guides',
                    items: [
                        'responses', 'props', 'scroll-and-live', 'shared-data', 'validation', 'error-pages',
                        'security', 'ssr', 'devtools', 'testing',
                    ],
                },
                {
                    label: 'Frameworks',
                    items: ['spring-boot', 'ktor', 'servlet', 'custom-adapter'],
                },
                {
                    label: 'Reference',
                    items: ['configuration', 'coverage'],
                },
            ],
        }),
    ],
})
