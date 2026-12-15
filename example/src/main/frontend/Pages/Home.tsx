import { Deferred, Head, router } from '@inertiajs/react'
import Layout from '../Layout'

type Props = { time: string; rendered: string; stats?: { users: number } }

export default function Home({ time, rendered, stats }: Props) {
    return (
        <Layout>
            <Head title="Home" />
            <h1>Home</h1>
            <p>Time: <span id="time">{time}</span></p>
            <p>Rendered: <span id="rendered">{rendered}</span></p>
            <button onClick={() => router.reload({ only: ['time'] })}>Reload the time only</button>
            <Deferred data="stats" fallback={<p>Loading stats…</p>}>
                <p id="stats">{stats?.users} users</p>
            </Deferred>
            <Deferred data="report" fallback={<p>Loading report…</p>} rescue={<p id="rescue">The report is unavailable.</p>}>
                <p>Report</p>
            </Deferred>
        </Layout>
    )
}
