import fs from 'node:fs'
import type { AddressInfo } from 'node:net'
import type { Plugin } from 'vite'

/** Tells the Spring application where the dev server runs, for as long as it runs. */
export default function hotFile(path = 'vite.hot'): Plugin {
    return {
        name: 'inertia-hot-file',
        apply: 'serve',
        configureServer(server) {
            server.httpServer?.once('listening', () => {
                const { port } = server.httpServer!.address() as AddressInfo
                const protocol = server.config.server.https ? 'https' : 'http'
                fs.writeFileSync(path, `${protocol}://localhost:${port}`)
            })
            process.once('exit', () => fs.rmSync(path, { force: true }))
            for (const signal of ['SIGINT', 'SIGTERM', 'SIGHUP'] as const) {
                process.once(signal, () => process.exit())
            }
        },
    }
}
