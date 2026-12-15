import { Head, InfiniteScroll, router } from '@inertiajs/react'
import Layout from '../Layout'

type User = { id: number; name: string; email: string }

export default function Users({ users }: { users: { data: User[] } }) {
    return (
        <Layout>
            <Head title="Users" />
            <h1>Users</h1>
            <InfiniteScroll data="users">
                {users.data.map((user) => (
                    <p key={user.id} className="user" style={{ padding: '0.5rem 0' }}>
                        {user.name} ({user.email}){' '}
                        <button onClick={() => router.delete(`/users/${user.id}`)}>Delete</button>
                    </p>
                ))}
            </InfiniteScroll>
        </Layout>
    )
}
