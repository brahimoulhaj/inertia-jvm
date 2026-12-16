import inertia from '@inertiajs/vite'
import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'
import hotFile from './vite/hot-file.ts'

export default defineConfig({
    root: 'src/main/frontend',
    plugins: [react(), inertia(), hotFile()],
    server: { cors: true },
    build: {
        manifest: true,
        outDir: '../resources/static',
        emptyOutDir: true,
        rollupOptions: { input: 'main.tsx' },
    },
})
