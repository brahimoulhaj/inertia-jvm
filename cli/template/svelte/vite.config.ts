import inertia from '@inertiajs/vite'
import { svelte } from '@sveltejs/vite-plugin-svelte'
import { defineConfig } from 'vite'
import hotFile from './vite/hot-file.ts'

export default defineConfig({
    root: 'src/main/frontend',
    plugins: [svelte(), inertia(), hotFile()],
    server: { cors: true },
    build: {
        manifest: true,
        outDir: '../resources/static',
        emptyOutDir: true,
        rollupOptions: { input: 'main.ts' },
    },
})
