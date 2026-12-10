import { useState } from 'react'
import type { FormEvent } from 'react'
import { useNavigate } from 'react-router'
import { authenticate } from '../api/auth'

export default function AuthPage() {
  const [register, setRegister] = useState(false)
  const [error, setError] = useState('')
  const navigate = useNavigate()

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    try {
      await authenticate(register ? '/api/auth/register' : '/api/auth/login', {
        ...(register ? { email: String(form.get('email')) } : {}),
        username: String(form.get('username')),
        password: String(form.get('password')),
      })
      navigate('/')
      window.location.reload()
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Authentication failed')
    }
  }

  return (
    <section className="mx-auto max-w-md">
      <h1 className="mb-4 text-2xl font-bold">{register ? 'Create account' : 'Log in'}</h1>
      <form className="grid gap-3" onSubmit={submit}>
        {register && <input name="email" type="email" required placeholder="Email" className="rounded border p-2" />}
        <input name="username" required minLength={3} maxLength={32} placeholder="Username" className="rounded border p-2" />
        <input name="password" type="password" required minLength={8} placeholder="Password" className="rounded border p-2" />
        {error && <p className="text-red-600">{error}</p>}
        <button className="rounded bg-blue-300 px-3 py-2" type="submit">{register ? 'Register' : 'Log in'}</button>
      </form>
      <button className="mt-4 underline" onClick={() => setRegister(!register)}>
        {register ? 'Already have an account? Log in' : 'Need an account? Register'}
      </button>
      {!register && <a className="mt-3 block underline" href="/auth/login">Continue with Google</a>}
    </section>
  )
}
