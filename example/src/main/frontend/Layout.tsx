import { Link, usePage } from '@inertiajs/react'
import type { ReactNode } from 'react'

export default function Layout({ children }: { children: ReactNode }) {
    const { props, flash } = usePage<{ app: { name: string } }>()

    return (
        <main style={{ maxWidth: 640, margin: '2rem auto', fontFamily: 'system-ui' }}>
            <nav style={{ display: 'flex', gap: '1rem' }}>
                <strong>{props.app.name}</strong>
                <Link href="/">Home</Link>
                <Link href="/users">Users</Link>
                <Link href="/users/new">New user</Link>
            </nav>
            {typeof flash?.message === 'string' && <p role="status">{flash.message}</p>}
            {children}
        </main>
    )
}
