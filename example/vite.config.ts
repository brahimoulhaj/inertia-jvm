import inertia from '@inertiajs/vite'
import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'
import hotFile from './vite/hot-file'

export default defineConfig(({ isSsrBuild }) => ({
    root: 'src/main/frontend',
    plugins: [react(), inertia({ ssr: { entry: 'main.tsx', host: '127.0.0.1' } }), hotFile()],
    server: { cors: true },
    build: {
        manifest: !isSsrBuild,
        outDir: isSsrBuild ? '../../../build/ssr' : '../resources/static',
        emptyOutDir: true,
        rollupOptions: { input: 'main.tsx' },
    },
}))
