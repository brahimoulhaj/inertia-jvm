import { Head, useForm } from '@inertiajs/react'
import Layout from '../Layout'

export default function CreateUser() {
    const form = useForm({ name: '', email: '' })

    return (
        <Layout>
            <Head title="New user" />
            <h1>New user</h1>
            <form
                onSubmit={(event) => {
                    event.preventDefault()
                    form.post('/users')
                }}
            >
                {(['name', 'email'] as const).map((field) => (
                    <p key={field}>
                        <label>
                            {field} <input name={field} value={form.data[field]} onChange={(e) => form.setData(field, e.target.value)} />
                        </label>{' '}
                        <span className="error">{form.errors[field]}</span>
                    </p>
                ))}
                <button disabled={form.processing}>Create</button>
            </form>
        </Layout>
    )
}
