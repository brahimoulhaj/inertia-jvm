// Serves the combined multi-version docs build (`dist/` at /inertia-jvm/ and `dist/main/` at /inertia-jvm/main/),
// matching GitHub Pages behavior including trailing-slash redirects.
import fs from 'node:fs'
import http from 'node:http'
import path from 'node:path'
import { ROOT_BASE } from '../src/site.mjs'

const distDir = new URL('../dist/', import.meta.url).pathname
const port = Number(process.env.PORT ?? 4321)

const MIME = {
    '.html': 'text/html; charset=utf-8',
    '.js': 'text/javascript; charset=utf-8',
    '.mjs': 'text/javascript; charset=utf-8',
    '.css': 'text/css; charset=utf-8',
    '.svg': 'image/svg+xml',
    '.png': 'image/png',
    '.jpg': 'image/jpeg',
    '.webp': 'image/webp',
    '.woff2': 'font/woff2',
    '.woff': 'font/woff',
    '.json': 'application/json; charset=utf-8',
    '.xml': 'application/xml; charset=utf-8',
    '.md': 'text/markdown; charset=utf-8',
    '.wasm': 'application/wasm',
    '.pf_fragment': 'application/octet-stream',
    '.pf_index': 'application/octet-stream',
    '.pf_meta': 'application/octet-stream',
    '.pagefind': 'application/octet-stream',
}

const server = http.createServer((req, res) => {
    const url = new URL(req.url ?? '/', `http://localhost:${port}`)
    const pathname = decodeURIComponent(url.pathname)

    if (pathname === '/' || pathname === ROOT_BASE) {
        res.writeHead(302, { Location: `${ROOT_BASE}/${url.search}` })
        res.end()
        return
    }

    if (!pathname.startsWith(`${ROOT_BASE}/`)) {
        res.writeHead(404, { 'Content-Type': 'text/plain; charset=utf-8' })
        res.end('Not found')
        return
    }

    const rel = pathname.slice(ROOT_BASE.length + 1)
    const target = path.resolve(distDir, rel)
    if (!target.startsWith(path.resolve(distDir))) {
        res.writeHead(403)
        res.end()
        return
    }

    if (fs.existsSync(target) && fs.statSync(target).isDirectory()) {
        if (!pathname.endsWith('/')) {
            res.writeHead(302, { Location: `${pathname}/${url.search}` })
            res.end()
            return
        }
        const indexFile = path.join(target, 'index.html')
        if (fs.existsSync(indexFile)) {
            res.writeHead(200, { 'Content-Type': MIME['.html'] })
            fs.createReadStream(indexFile).pipe(res)
            return
        }
    } else if (fs.existsSync(target) && fs.statSync(target).isFile()) {
        const ext = path.extname(target)
        res.writeHead(200, { 'Content-Type': MIME[ext] ?? 'application/octet-stream' })
        fs.createReadStream(target).pipe(res)
        return
    }

    const notFound = path.join(distDir, '404.html')
    res.writeHead(404, { 'Content-Type': MIME['.html'] })
    if (fs.existsSync(notFound)) {
        fs.createReadStream(notFound).pipe(res)
    } else {
        res.end('404 Not Found')
    }
})

server.listen(port, () => {
    console.log(`Previewing versioned docs at:`)
    console.log(`  0.x  (default): http://localhost:${port}${ROOT_BASE}/`)
    console.log(`  main (branch):  http://localhost:${port}${ROOT_BASE}/main/`)
})
