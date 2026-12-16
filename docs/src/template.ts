const files = import.meta.glob<string>('../../cli/template/**/*', { query: '?raw', import: 'default', eager: true })

/** A file that `npx inertia-jvm init` adds, below `common` or the name of the client library. */
export function template(file: string): string {
    const content = files[`../../cli/template/${file}`]
    if (content === undefined) throw new Error(`cli/template has no ${file}`)
    return content
}
