import { Head } from '@inertiajs/react'
import Layout from '../Layout'

export default function ErrorPage({ status }: { status: number }) {
    return (
        <Layout>
            <Head title={String(status)} />
            <h1>{status === 404 ? 'Page not found' : 'Something went wrong'}</h1>
        </Layout>
    )
}
