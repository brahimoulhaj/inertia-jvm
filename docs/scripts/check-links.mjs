// Fails the build when an internal link or anchor points nowhere.
import fs from 'node:fs'
import path from 'node:path'
import { BASE } from '../src/site.mjs'

const dist = new URL('../dist/', import.meta.url).pathname
const pages = fs.readdirSync(dist, { recursive: true }).filter((file) => file.endsWith('.html'))
const html = new Map(pages.map((file) => [file, fs.readFileSync(path.join(dist, file), 'utf8')]))
const broken = []

for (const [file, content] of html) {
    const current = `${BASE}/${file.replace(/index\.html$/, '')}`
    for (const [tag, href] of content.matchAll(/<a\b[^>]*?\shref="([^"]*)"[^>]*>/g)) {
        if (/\bdata-version-link\b/.test(tag)) continue
        if (/^[a-z]+:/i.test(href)) continue
        const { pathname, hash } = new URL(href, `http://docs${current}`)
        const target = decodeURI(pathname).slice(BASE.length + 1)
        const page = target === '' || target.endsWith('/') ? `${target}index.html` : target
        const found = pathname.startsWith(`${BASE}/`) && fs.existsSync(path.join(dist, page))
        if (!found || (hash && !html.get(page)?.includes(`id="${decodeURIComponent(hash.slice(1))}"`))) {
            broken.push(`${file}: ${href}`)
        }
    }
}

if (broken.length) {
    console.error(`Broken links:\n${broken.join('\n')}`)
    process.exit(1)
}
console.log(`Links of ${pages.length} pages are fine`)
