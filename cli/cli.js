#!/usr/bin/env node
import { spawnSync } from 'node:child_process'
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const HELP = `Sets up an Inertia.js frontend in a Spring Boot or Ktor project.

Usage, in the folder that holds build.gradle or pom.xml:

  npx inertia-jvm init       Add what is missing: package.json, Vite, the client library, the
                             root template, a first page and skills for AI agents. Existing files stay
                             as they are.
  npx inertia-jvm skills     Add the skills for AI agents, or update them

Options:
  --react, --vue, --svelte   The library that renders the pages. Default: the one the project uses, or React
  --no-install               Do not install npm packages
  --no-skills                Do not add skills for AI agents
`

const HERE = path.dirname(fileURLToPath(import.meta.url))
const DOCS = 'https://brahimoulhaj.github.io/inertia-jvm'
// The release of the library that the printed dependency names
const LIBRARY_VERSION = '0.5.0'

const STATIC = 'src/main/resources/static'
// Major versions only: a caret would need escaping on Windows
const COMMON_PACKAGES = ['@inertiajs/vite@3', '@types/node@22', 'vite@8']
const FRAMEWORKS = {
    react: {
        name: 'React',
        entry: 'main.tsx',
        typecheck: 'tsc --noEmit',
        detect: ['@inertiajs/react', '@vitejs/plugin-react'],
        packages: ['@inertiajs/react@3', 'react@19', 'react-dom@19'],
        devPackages: ['@types/react@19', '@types/react-dom@19', '@vitejs/plugin-react@6', 'typescript@7'],
    },
    vue: {
        name: 'Vue',
        entry: 'main.ts',
        typecheck: 'vue-tsc --noEmit',
        detect: ['@inertiajs/vue3', '@vitejs/plugin-vue'],
        packages: ['@inertiajs/vue3@3', 'vue@3'],
        // vue-tsc and svelte-check run on the JavaScript version of TypeScript
        devPackages: ['@vitejs/plugin-vue@6', 'typescript@6', 'vue-tsc@3'],
    },
    svelte: {
        name: 'Svelte',
        entry: 'main.ts',
        typecheck: 'svelte-check --tsconfig ./tsconfig.json',
        detect: ['@inertiajs/svelte', '@sveltejs/vite-plugin-svelte'],
        packages: ['@inertiajs/svelte@3', 'svelte@5'],
        devPackages: ['@sveltejs/vite-plugin-svelte@7', 'svelte-check@4', 'typescript@6'],
    },
}
// The entry module that the server expects by default
const DEFAULT_ENTRY = 'main.tsx'
const PROPERTIES = 'src/main/resources/application.properties'
const IGNORED = ['node_modules/', 'vite.hot', `${STATIC}/`]

function main() {
    const args = process.argv.slice(2)
    const command = args.find((arg) => !arg.startsWith('-'))
    const options = args.filter((arg) => arg.startsWith('-'))
    if (options.includes('--help') || options.includes('-h') || !command) {
        console.log(HELP)
        return
    }
    const frameworks = Object.keys(FRAMEWORKS).filter((name) => options.includes(`--${name}`))
    const known = ['--no-install', '--no-skills', ...Object.keys(FRAMEWORKS).map((name) => `--${name}`)]
    const unknown = [
        ...args.filter((arg) => !arg.startsWith('-') && arg !== command),
        ...options.filter((option) => !known.includes(option)),
    ]
    if (unknown.length || !['init', 'skills'].includes(command)) {
        fail(`Unknown argument: ${unknown[0] ?? command}\n\n${HELP}`)
    }
    if (command === 'skills') {
        addSkills(true)
        return
    }
    if (frameworks.length > 1) {
        fail(`Choose one of ${frameworks.map((name) => `--${name}`).join(' and ')}.`)
    }
    init({
        requested: frameworks[0],
        install: !options.includes('--no-install'),
        skills: !options.includes('--no-skills'),
    })
}

function init({ requested, install, skills }) {
    const buildFile = ['build.gradle.kts', 'build.gradle', 'pom.xml'].find((file) => fs.existsSync(file))
    if (!buildFile) {
        fail('There is no build.gradle, build.gradle.kts or pom.xml here. Run this in the folder of your application.')
    }
    const viteConfig = fs.readdirSync('.').find((file) => /^vite\.config\.[cm]?[jt]s$/.test(file))
    if (!viteConfig && hasOwnStaticFiles()) {
        fail(`${STATIC} holds files of yours, and the frontend build empties that folder.\n`
            + 'Move them to src/main/frontend/public, from where the build copies them back. Then run this again.')
    }

    const present = presentFramework(viteConfig)
    if (requested && present && requested !== present) {
        fail(`This project already uses ${FRAMEWORKS[present].name}. Run this without --${requested}, or remove the`
            + ` packages, vite.config and pages of ${FRAMEWORKS[present].name} first.`)
    }
    const framework = requested ?? present ?? 'react'
    const { entry } = FRAMEWORKS[framework]
    const configured = viteConfig && /vite\.hot|hot-file/.test(fs.readFileSync(viteConfig, 'utf8'))
    const firstPage = !hasPages()

    const manifest = updatePackageJson(framework)
    for (const [file, source] of templateFiles(framework)) {
        if (file === 'vite.config.ts' && viteConfig) {
            report('kept', viteConfig)
        } else if (file === 'vite/hot-file.ts' && configured) {
            continue
        } else if (file.includes('/Pages/') && !firstPage) {
            report('kept', 'src/main/frontend/Pages')
        } else {
            addFile(source, file)
        }
    }
    updateGitignore()
    const build = fs.readFileSync(buildFile, 'utf8')
    const ktor = /ktor/i.test(build)
    const setEntry = entry !== DEFAULT_ENTRY && !viteConfig && (ktor || !setEntryProperty(entry))
    if (skills) {
        addSkills(false)
    }
    if (install) {
        installPackages(manifest, FRAMEWORKS[framework])
    }
    printNextSteps(buildFile, {
        build, ktor, install, firstPage,
        compare: configured ? null : viteConfig,
        entry: setEntry ? entry : null,
    })
}

/** The framework that the project's packages or Vite config name. */
function presentFramework(viteConfig) {
    const { dependencies, devDependencies } = fs.existsSync('package.json') ? readJson('package.json') : {}
    const packages = { ...dependencies, ...devDependencies }
    const config = viteConfig ? fs.readFileSync(viteConfig, 'utf8') : ''
    return Object.keys(FRAMEWORKS).find((framework) =>
        FRAMEWORKS[framework].detect.some((name) => packages[name] || config.includes(`'${name}'`) || config.includes(`"${name}"`)))
}

/** Files to add, as pairs of target and source. */
function templateFiles(framework) {
    return ['common', framework]
        .flatMap((folder) => listFiles(path.join(HERE, 'template', folder))
            .map((file) => [file, path.join(HERE, 'template', folder, file)]))
        .sort(([a], [b]) => a < b ? -1 : 1)
}

/** Names the entry module in application.properties. Returns false where that file is not in use. */
function setEntryProperty(entry) {
    if (!fs.existsSync(PROPERTIES)) {
        return false
    }
    const text = fs.readFileSync(PROPERTIES, 'utf8')
    if (/^\s*inertia\.vite\.entry\s*[=:]/m.test(text)) {
        report('kept', PROPERTIES)
        return true
    }
    appendLines(PROPERTIES, text, [`inertia.vite.entry=${entry}`])
    report('updated', PROPERTIES)
    return true
}

function appendLines(file, text, lines) {
    const separator = text && !text.endsWith('\n') ? '\n' : ''
    fs.appendFileSync(file, `${separator}${lines.join('\n')}\n`)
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

function updatePackageJson(framework) {
    const scripts = { dev: 'vite', build: 'vite build', typecheck: FRAMEWORKS[framework].typecheck }
    if (!fs.existsSync('package.json')) {
        const name = path.basename(process.cwd()).toLowerCase().replace(/[^a-z0-9-]+/g, '-').replace(/^-+|-+$/g, '')
        const created = { name: name || 'app', private: true, type: 'module', scripts }
        fs.writeFileSync('package.json', `${JSON.stringify(created, null, 2)}\n`)
        report('created', 'package.json')
        return created
    }
    const text = fs.readFileSync('package.json', 'utf8')
    const manifest = readJson('package.json')
    const missing = Object.entries(scripts).filter(([name]) => !manifest.scripts?.[name])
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
        appendLines('.gitignore', text, missing)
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

function installPackages(manifest, { packages: runtime, devPackages }) {
    const present = { ...manifest.dependencies, ...manifest.devDependencies }
    const missing = (packages) => packages.filter((name) => !present[name.replace(/(.)@.*/, '$1')])
    const manager = packageManager(manifest)
    const add = manager === 'npm' ? 'install' : 'add'
    for (const [packages, flags] of [[missing(runtime), []], [missing([...COMMON_PACKAGES, ...devPackages]), ['-D']]]) {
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

function printNextSteps(buildFile, { build, ktor, compare, entry, install, firstPage }) {
    const steps = []
    if (!build.includes('com.azayr.inertia')) {
        steps.push(`Add the library to ${buildFile}:\n\n${indent(dependency(buildFile, ktor))}\n`)
    }
    if (entry) {
        const setting = ktor ? `install(InertiaPlugin) {\n    vite { entry = "${entry}" }\n}` : `inertia.vite.entry=${entry}`
        steps.push(`Name the entry module in ${ktor ? 'your application module' : 'your Spring configuration'}:\n\n${indent(setting)}\n`)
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
            + `    <version>${LIBRARY_VERSION}</version>\n</dependency>`
    }
    const coordinates = `com.azayr.inertia:${module}:${LIBRARY_VERSION}`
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
