#!/usr/bin/env node
import { spawnSync } from 'node:child_process'
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const HELP = `Sets up an Inertia.js frontend in a Spring Boot or Ktor project.

Usage, in the folder that holds build.gradle or pom.xml:

  npx inertia-jvm init       Add what is missing: package.json, Vite, React, the root template,
                             a first page and skills for AI agents. Existing files stay as they are.
  npx inertia-jvm skills     Add the skills for AI agents, or update them

Options:
  --no-install               Do not install npm packages
  --no-skills                Do not add skills for AI agents
`

const HERE = path.dirname(fileURLToPath(import.meta.url))
const DOCS = 'https://brahimoulhaj.github.io/inertia-jvm'
// Released together with the library, under the same version
const { version } = readJson(path.join(HERE, 'package.json'))

const STATIC = 'src/main/resources/static'
const SCRIPTS = { dev: 'vite', build: 'vite build', typecheck: 'tsc --noEmit' }
// Major versions only: a caret would need escaping on Windows
const PACKAGES = ['@inertiajs/react@3', 'react@19', 'react-dom@19']
const DEV_PACKAGES = [
    '@inertiajs/vite@3', '@types/node@22', '@types/react@19', '@types/react-dom@19', '@vitejs/plugin-react@6',
    'typescript', 'vite@8',
]
const IGNORED = ['node_modules/', 'vite.hot', `${STATIC}/`]

function main() {
    const args = process.argv.slice(2)
    const command = args.find((arg) => !arg.startsWith('-'))
    const options = args.filter((arg) => arg.startsWith('-'))
    if (options.includes('--help') || options.includes('-h') || !command) {
        console.log(HELP)
        return
    }
    const unknown = [
        ...args.filter((arg) => !arg.startsWith('-') && arg !== command),
        ...options.filter((option) => !['--no-install', '--no-skills'].includes(option)),
    ]
    if (unknown.length || !['init', 'skills'].includes(command)) {
        fail(`Unknown argument: ${unknown[0] ?? command}\n\n${HELP}`)
    }
    if (command === 'skills') {
        addSkills(true)
        return
    }
    init({ install: !options.includes('--no-install'), skills: !options.includes('--no-skills') })
}

function init({ install, skills }) {
    const buildFile = ['build.gradle.kts', 'build.gradle', 'pom.xml'].find((file) => fs.existsSync(file))
    if (!buildFile) {
        fail('There is no build.gradle, build.gradle.kts or pom.xml here. Run this in the folder of your application.')
    }
    const viteConfig = fs.readdirSync('.').find((file) => /^vite\.config\.[cm]?[jt]s$/.test(file))
    if (!viteConfig && hasOwnStaticFiles()) {
        fail(`${STATIC} holds files of yours, and the frontend build empties that folder.\n`
            + 'Move them to src/main/frontend/public, from where the build copies them back. Then run this again.')
    }

    const configured = viteConfig && /vite\.hot|hot-file/.test(fs.readFileSync(viteConfig, 'utf8'))
    const firstPage = !hasPages()

    const manifest = updatePackageJson()
    for (const file of listFiles(path.join(HERE, 'template'))) {
        if (file === 'vite.config.ts' && viteConfig) {
            report('kept', viteConfig)
        } else if (file === 'vite/hot-file.ts' && configured) {
            continue
        } else if (file.includes('/Pages/') && !firstPage) {
            report('kept', 'src/main/frontend/Pages')
        } else {
            addFile(path.join(HERE, 'template', file), file)
        }
    }
    updateGitignore()
    if (skills) {
        addSkills(false)
    }
    if (install) {
        installPackages(manifest)
    }
    printNextSteps(buildFile, { compare: configured ? null : viteConfig, install, firstPage })
}

/** Files in the output folder that no Vite build has put there. */
function hasOwnStaticFiles() {
    return fs.existsSync(STATIC) && !fs.existsSync(`${STATIC}/.vite/manifest.json`)
        && listFiles(STATIC).some((file) => !path.basename(file).startsWith('.'))
}

function hasPages() {
    return ['Pages', 'pages'].some((folder) => {
        const pages = `src/main/frontend/${folder}`
        return fs.existsSync(pages) && listFiles(pages).length > 0
    })
}

function updatePackageJson() {
    if (!fs.existsSync('package.json')) {
        const name = path.basename(process.cwd()).toLowerCase().replace(/[^a-z0-9-]+/g, '-').replace(/^-+|-+$/g, '')
        const created = { name: name || 'app', private: true, type: 'module', scripts: SCRIPTS }
        fs.writeFileSync('package.json', `${JSON.stringify(created, null, 2)}\n`)
        report('created', 'package.json')
        return created
    }
    const text = fs.readFileSync('package.json', 'utf8')
    const manifest = readJson('package.json')
    const missing = Object.entries(SCRIPTS).filter(([name]) => !manifest.scripts?.[name])
    if (!missing.length) {
        report('kept', 'package.json')
        return manifest
    }
    manifest.scripts = { ...manifest.scripts, ...Object.fromEntries(missing) }
    const indent = /^([ \t]+)"/m.exec(text)?.[1] ?? 2
    fs.writeFileSync('package.json', `${JSON.stringify(manifest, null, indent)}\n`)
    report('updated', `package.json (scripts: ${missing.map(([name]) => name).join(', ')})`)
    return manifest
}

function updateGitignore() {
    const text = fs.existsSync('.gitignore') ? fs.readFileSync('.gitignore', 'utf8') : ''
    const normalize = (line) => line.trim().replace(/^\/|\/$/g, '')
    const present = new Set(text.split('\n').map(normalize))
    const missing = IGNORED.filter((line) => !present.has(normalize(line)))
    if (missing.length) {
        const separator = text && !text.endsWith('\n') ? '\n' : ''
        fs.appendFileSync('.gitignore', `${separator}${missing.join('\n')}\n`)
        report(text ? 'updated' : 'created', '.gitignore')
    }
}

/** Adds skills to `.agents/skills`, the folder most agents share. Claude Code reads its own, so that links to them. */
function addSkills(overwrite) {
    for (const name of fs.readdirSync(path.join(HERE, 'skills'))) {
        for (const file of listFiles(path.join(HERE, 'skills', name))) {
            addFile(path.join(HERE, 'skills', name, file), `.agents/skills/${name}/${file}`, overwrite)
        }
        if (fs.existsSync('.claude') || fs.existsSync('CLAUDE.md')) {
            linkSkill(name)
        }
    }
}

function linkSkill(name) {
    const link = `.claude/skills/${name}`
    if (fs.lstatSync(link, { throwIfNoEntry: false })) {
        report('kept', link)
        return
    }
    fs.mkdirSync('.claude/skills', { recursive: true })
    try {
        fs.symlinkSync(`../../.agents/skills/${name}`, link, 'dir')
        report('linked', link)
    } catch {
        // Windows allows links in developer mode only
        report('skipped', `${link}. For Claude Code, copy .agents/skills/${name} there.`)
    }
}

function addFile(source, target, overwrite = false) {
    const exists = fs.existsSync(target)
    if (exists && (!overwrite || fs.readFileSync(source).equals(fs.readFileSync(target)))) {
        report('kept', target)
        return
    }
    fs.mkdirSync(path.dirname(target), { recursive: true })
    fs.copyFileSync(source, target)
    report(exists ? 'updated' : 'created', target)
}

function installPackages(manifest) {
    const present = { ...manifest.dependencies, ...manifest.devDependencies }
    const missing = (packages) => packages.filter((name) => !present[name.replace(/(.)@.*/, '$1')])
    const manager = packageManager(manifest)
    const add = manager === 'npm' ? 'install' : 'add'
    for (const [packages, flags] of [[missing(PACKAGES), []], [missing(DEV_PACKAGES), ['-D']]]) {
        if (!packages.length) continue
        const args = [add, ...flags, ...packages]
        console.log(`\n> ${manager} ${args.join(' ')}`)
        // npm is a script on Windows, which only a shell can run
        const { status } = spawnSync(manager, args, { stdio: 'inherit', shell: process.platform === 'win32' })
        if (status !== 0) {
            fail('\nThe packages could not be installed. The files are in place, so you can run this again.')
        }
    }
}

function packageManager(manifest) {
    const locks = { 'pnpm-lock.yaml': 'pnpm', 'yarn.lock': 'yarn', 'bun.lock': 'bun', 'bun.lockb': 'bun', 'package-lock.json': 'npm' }
    const lock = Object.keys(locks).find((file) => fs.existsSync(file))
    return lock ? locks[lock] : /^(npm|pnpm|yarn|bun)@/.exec(manifest.packageManager ?? '')?.[1] ?? 'npm'
}

function printNextSteps(buildFile, { compare, install, firstPage }) {
    const build = fs.readFileSync(buildFile, 'utf8')
    const ktor = /ktor/i.test(build)
    const steps = []
    if (!build.includes('com.azayr.inertia')) {
        steps.push(`Add the library to ${buildFile}:\n\n${indent(dependency(buildFile, ktor))}\n`)
    }
    if (compare) {
        steps.push(`Compare your ${compare} with ${DOCS}/manual-setup/`)
    }
    if (!install) {
        steps.push('Install the npm packages')
    }
    if (firstPage) {
        steps.push(`Return Inertia.render("Home", ...) from a ${ktor ? 'route' : 'controller'}: ${DOCS}/quick-start/`)
    }
    steps.push('Run `npm run dev` next to your application, and open the application\'s URL')
    console.log(`\nNext:\n${steps.map((step, i) => `  ${i + 1}. ${step}`).join('\n')}`)
}

function dependency(buildFile, ktor) {
    const module = ktor ? 'inertia-ktor' : 'inertia-spring-boot-starter'
    if (buildFile === 'pom.xml') {
        return `<dependency>\n    <groupId>com.azayr.inertia</groupId>\n    <artifactId>${module}</artifactId>\n`
            + `    <version>${version}</version>\n</dependency>`
    }
    const coordinates = `com.azayr.inertia:${module}:${version}`
    return buildFile.endsWith('.kts') ? `implementation("${coordinates}")` : `implementation '${coordinates}'`
}

function indent(text) {
    return text.replace(/^/gm, '       ')
}

/** Files below a folder, relative to it, with forward slashes. */
function listFiles(folder) {
    return fs.readdirSync(folder, { recursive: true, withFileTypes: true })
        .filter((entry) => entry.isFile())
        .map((entry) => path.relative(folder, path.join(entry.parentPath, entry.name)).replaceAll('\\', '/'))
        .sort()
}

function readJson(file) {
    try {
        return JSON.parse(fs.readFileSync(file, 'utf8'))
    } catch (error) {
        return fail(`${file} is not valid JSON: ${error.message}`)
    }
}

function report(action, file) {
    console.log(`  ${action.padEnd(8)} ${file}`)
}

function fail(message) {
    console.error(message)
    process.exit(1)
}

main()
