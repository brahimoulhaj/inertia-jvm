import inertia from '@inertiajs/vite'
import vue from '@vitejs/plugin-vue'
import { defineConfig } from 'vite'
import hotFile from './vite/hot-file.ts'

export default defineConfig({
    root: 'src/main/frontend',
    plugins: [vue(), inertia(), hotFile()],
    server: { cors: true },
    build: {
        manifest: true,
        outDir: '../resources/static',
        emptyOutDir: true,
        rollupOptions: { input: 'main.ts' },
    },
})
