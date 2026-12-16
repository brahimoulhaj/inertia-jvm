import type { APIRoute } from 'astro'
import { getCollection } from 'astro:content'
import { coverage } from '../coverage'
import { template } from '../template'
import { BASE, SITE, VERSION } from '../site.mjs'

/** Serves every page as Markdown, for "Copy page" and for tools that read the docs. */
export async function getStaticPaths() {
    const pages = await getCollection('docs', ({ id }) => id !== 'index')
    return pages.map((page) => ({ params: { slug: page.id }, props: { page } }))
}

export const GET: APIRoute = ({ props: { page } }) => {
    const body = page.body
        .replace(/^\s*(import .*\n)+/, '')
        .replace(/^( *)<TabItem label="(.*?)".*>$/gm, '$1**$2**')
        .replace(/^ *<\/?(Tabs|TabItem|Steps).*>\n/gm, '')
        .replace('<Coverage />', coverage)
        .replace(/^( *)<Code code=\{template\("(.*?)"\)\} lang="(.*?)" title="(.*?)" \/>$/gm, (_, indent, source, lang, file) =>
            `\`\`\`${lang} title="${file}"\n${template(source)}\`\`\``.replace(/^(?=.)/gm, indent))
        .replaceAll('](/', `](${SITE}${BASE}/`)
        .replaceAll('%VERSION%', VERSION)
        .trim()
    return new Response(`# ${page.data.title}\n\n${page.data.description ?? ''}\n\n${body}\n`)
}
