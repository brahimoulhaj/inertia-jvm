import assert from 'node:assert/strict'
import { spawnSync } from 'node:child_process'
import fs from 'node:fs'
import os from 'node:os'
import path from 'node:path'
import { test } from 'node:test'

const root = path.join(import.meta.dirname, '..')

/** Runs the command in a project that holds the given files. */
function run(files, ...args) {
    const cwd = fs.mkdtempSync(path.join(os.tmpdir(), 'inertia-jvm-'))
    for (const [name, content] of Object.entries(files)) {
        fs.mkdirSync(path.dirname(path.join(cwd, name)), { recursive: true })
        fs.writeFileSync(path.join(cwd, name), content)
    }
    return again(cwd, ...args)
}

function again(cwd, ...args) {
    const { status, stdout, stderr } = spawnSync(process.execPath, [path.join(root, 'cli.js'), ...args], { cwd, encoding: 'utf8' })
    return {
        cwd, status, output: stdout + stderr,
        has: (file) => fs.existsSync(path.join(cwd, file)),
        read: (file) => fs.readFileSync(path.join(cwd, file), 'utf8'),
    }
}

const init = (files, ...options) => run(files, 'init', '--no-install', ...options)

test('sets up an empty Spring Boot project', () => {
    const project = init({ 'build.gradle': 'org.springframework.boot' })

    assert.equal(project.status, 0, project.output)
    for (const file of ['vite.config.ts', 'vite/hot-file.ts', 'tsconfig.json', 'src/main/frontend/main.tsx',
        'src/main/frontend/Pages/Home.tsx', 'src/main/resources/templates/app.html',
        '.agents/skills/inertia-jvm-pages/SKILL.md']) {
        assert.ok(project.has(file), file)
    }
    assert.equal(JSON.parse(project.read('package.json')).type, 'module')
    assert.match(project.read('.gitignore'), /^vite\.hot$/m)
    assert.match(project.output, /implementation 'com\.azayr\.inertia:inertia-spring-boot-starter:\d/)
})

test('names the dependency for the build tool and framework', () => {
    assert.match(init({ 'build.gradle.kts': 'io.ktor.plugin' }).output, /implementation\("com\.azayr\.inertia:inertia-ktor:/)
    assert.match(init({ 'pom.xml': '<project/>' }).output, /<artifactId>inertia-spring-boot-starter<\/artifactId>/)
    assert.doesNotMatch(init({ 'build.gradle': 'com.azayr.inertia:x' }).output, /Add the library/)
})

test('keeps existing files', () => {
    const files = {
        'build.gradle': '',
        'package.json': '{\n\t"name": "mine",\n\t"scripts": {\n\t\t"dev": "mine"\n\t}\n}\n',
        'vite.config.js': 'mine',
        'src/main/frontend/Pages/Users.tsx': 'mine',
        'src/main/resources/templates/app.html': 'mine',
        '.gitignore': '/node_modules\nbuild/',
    }
    const project = init(files)

    assert.equal(project.read('vite.config.js'), 'mine')
    assert.equal(project.read('src/main/resources/templates/app.html'), 'mine')
    assert.ok(!project.has('vite.config.ts'))
    assert.ok(!project.has('src/main/frontend/Pages/Home.tsx'))
    assert.equal(project.read('.gitignore'), '/node_modules\nbuild/\nvite.hot\nsrc/main/resources/static/\n')
    const manifest = JSON.parse(project.read('package.json'))
    assert.deepEqual([manifest.name, manifest.type, manifest.scripts.dev, manifest.scripts.build], ['mine', undefined, 'mine', 'vite build'])
    assert.match(project.read('package.json'), /^\t"name"/m)
})

const PROPERTIES = 'src/main/resources/application.properties'

for (const [framework, page, client] of [['vue', 'Home.vue', '@inertiajs/vue3'], ['svelte', 'Home.svelte', '@inertiajs/svelte']]) {
    test(`sets up ${framework}`, () => {
        const project = init({ 'build.gradle': '', [PROPERTIES]: 'server.port=1' }, `--${framework}`)

        assert.equal(project.status, 0, project.output)
        assert.ok(project.has(`src/main/frontend/Pages/${page}`))
        assert.ok(project.has('vite/hot-file.ts') && project.has('src/main/resources/templates/app.html'))
        assert.ok(!project.has('src/main/frontend/main.tsx'))
        assert.ok(project.read('src/main/frontend/main.ts').includes(client))
        assert.equal(project.read(PROPERTIES), 'server.port=1\ninertia.vite.entry=main.ts\n')
        assert.doesNotMatch(project.output, /Name the entry module/)

        const second = again(project.cwd, 'init', '--no-install')
        assert.equal(second.status, 0, second.output)
        assert.doesNotMatch(second.output, /created|updated/)
        assert.match(again(project.cwd, 'init', '--react', '--no-install').output, /already uses/)
    })
}

test('uses React by default, which needs no entry setting', () => {
    const files = { 'build.gradle': '', [PROPERTIES]: '' }
    for (const project of [init(files), init(files, '--react')]) {
        assert.ok(project.has('src/main/frontend/Pages/Home.tsx'))
        assert.equal(project.read(PROPERTIES), '')
    }
})

test('follows the framework of an existing project', () => {
    const project = init({ 'build.gradle': '', 'package.json': '{"dependencies":{"@inertiajs/vue3":"^3"}}' })
    assert.ok(project.has('src/main/frontend/Pages/Home.vue'))
})

test('says where to name the entry module when it cannot', () => {
    assert.match(init({ 'build.gradle': 'ktor' }, '--vue').output, /vite \{ entry = "main\.ts" \}/)
    assert.match(init({ 'build.gradle': '', 'src/main/resources/application.yml': '' }, '--vue').output, /inertia\.vite\.entry=main\.ts/)
})

test('takes one framework only', () => {
    const project = init({ 'build.gradle': '' }, '--vue', '--svelte')
    assert.equal(project.status, 1)
    assert.ok(!project.has('package.json'))
})

test('leaves a frontend that already has a hot file plugin alone', () => {
    const project = init({ 'build.gradle': '', 'vite.config.ts': "writeFileSync('vite.hot')" })
    assert.ok(!project.has('vite/hot-file.ts'))
    assert.doesNotMatch(project.output, /Compare/)
    assert.match(init({ 'build.gradle': '', 'vite.config.ts': '' }).output, /Compare your vite\.config\.ts/)
})

test('changes nothing the second time', () => {
    const { cwd } = init({ 'build.gradle': '' })
    const snapshot = () => fs.readdirSync(cwd, { recursive: true }).sort()
        .map((file) => [file, fs.statSync(path.join(cwd, file)).mtimeMs])
    const before = snapshot()

    const second = again(cwd, 'init', '--no-install')

    assert.deepEqual(snapshot(), before)
    assert.doesNotMatch(second.output, /created|updated/)
})

test('stops before the build could delete static files', () => {
    const project = init({ 'build.gradle': '', 'src/main/resources/static/logo.svg': '<svg/>' })

    assert.equal(project.status, 1)
    assert.match(project.output, /src\/main\/frontend\/public/)
    assert.ok(!project.has('package.json'))
})

test('needs an application and known arguments', () => {
    assert.equal(init({}).status, 1)
    assert.equal(run({ 'build.gradle': '' }, 'init', '--nope').status, 1)
    assert.equal(run({ 'build.gradle': '' }, 'instal').status, 1)
    assert.equal(run({}, '--help').status, 0)
})

test('updates skills on request only', () => {
    const skill = '.agents/skills/inertia-jvm-forms/SKILL.md'
    const { cwd } = init({ 'build.gradle': '', [skill]: 'old' })
    assert.equal(fs.readFileSync(path.join(cwd, skill), 'utf8'), 'old')
    assert.match(again(cwd, 'skills').read(skill), /^---\nname: inertia-jvm-forms\n/)
})

test('links skills for Claude Code where it is used', () => {
    const link = '.claude/skills/inertia-jvm-pages/SKILL.md'
    assert.ok(!init({ 'build.gradle': '' }).has('.claude'))
    assert.match(init({ 'build.gradle': '', 'CLAUDE.md': '' }).read(link), /^---/)
})

test('skills follow the Agent Skills format', () => {
    for (const name of fs.readdirSync(path.join(root, 'skills'))) {
        const [, frontmatter] = fs.readFileSync(path.join(root, 'skills', name, 'SKILL.md'), 'utf8').split(/^---$/m)
        assert.match(frontmatter, new RegExp(`^name: ${name}$`, 'm'))
        const description = /^description: (.*)$/m.exec(frontmatter)[1]
        assert.ok(description.length <= 1024 && !description.includes(': '), name)
    }
})

test('the example uses the same hot file plugin', () => {
    assert.equal(fs.readFileSync(path.join(root, 'template/common/vite/hot-file.ts'), 'utf8'),
        fs.readFileSync(path.join(root, '../example/vite/hot-file.ts'), 'utf8'))
})

test('prints the version of the library that the docs name', () => {
    const version = /VERSION = '(.*?)'/.exec(fs.readFileSync(path.join(root, '../docs/src/site.mjs'), 'utf8'))[1]
    assert.ok(init({ 'build.gradle': '' }).output.includes(`inertia-spring-boot-starter:${version}'`))
})
