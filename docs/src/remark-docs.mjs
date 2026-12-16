import { BASE, VERSION } from './site.mjs'

/** Fills in `%VERSION%` in code, and adds the base path to links such as `/props/`. */
export default function remarkDocs() {
    return function walk(node) {
        if (node.type === 'code' || node.type === 'inlineCode') {
            node.value = node.value.replaceAll('%VERSION%', VERSION)
        }
        if ((node.type === 'link' || node.type === 'definition') && /^\/(?!\/)/.test(node.url)) {
            node.url = BASE + node.url
        }
        node.children?.forEach((child) => void walk(child))
    }
}
