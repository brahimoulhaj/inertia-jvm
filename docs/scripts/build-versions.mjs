// Builds both `0.x` (into dist/) and `main` (into dist/main/) for local multi-version preview.
import { execFileSync } from 'node:child_process'
import fs from 'node:fs'
import path from 'node:path'

const docsDir = new URL('../', import.meta.url).pathname
const distDir = path.join(docsDir, 'dist')
const mainStage = path.join(docsDir, '.main-dist')

const runBuild = (version) => {
    execFileSync(process.execPath, [path.join(docsDir, 'node_modules/astro/bin/astro.mjs'), 'build'], {
        cwd: docsDir,
        stdio: 'inherit',
        env: { ...process.env, DOCS_VERSION: version },
    })
    execFileSync(process.execPath, [path.join(docsDir, 'scripts/check-links.mjs')], {
        cwd: docsDir,
        stdio: 'inherit',
        env: { ...process.env, DOCS_VERSION: version },
    })
}

fs.rmSync(mainStage, { recursive: true, force: true })

console.log('Building main (/inertia-jvm/main/)...')
runBuild('main')
fs.renameSync(distDir, mainStage)

console.log('Building 0.x (/inertia-jvm/)...')
runBuild('0.x')
fs.renameSync(mainStage, path.join(distDir, 'main'))

console.log('Combined build ready in docs/dist/ (0.x at /inertia-jvm/, main at /inertia-jvm/main/)')
