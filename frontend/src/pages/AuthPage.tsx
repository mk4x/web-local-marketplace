import { useState } from 'react'
import type { SubmitEvent } from 'react'
import { Link, useLocation, useNavigate } from 'react-router'
import {
  Alert,
  Button,
  Link as MuiLink,
  Stack,
  TextField,
  Typography,
} from '@mui/material'
import { authenticate } from '../api/auth'

type Fields = { email?: string; username?: string; password?: string }

export default function AuthPage() {
  const [fields, setFields] = useState<Fields>({})
  const [error, setError] = useState('')
  const register = useLocation().pathname === '/register'
  const navigate = useNavigate()

  function validate(form: FormData) {
    const email = String(form.get('email') ?? '').trim()
    const username = String(form.get('username') ?? '').trim()
    const password = String(form.get('password') ?? '')
    const next: Fields = {}
    if (register && (!email || !/^\S+@\S+\.\S+$/.test(email)))
      next.email = 'Enter a valid email address.'
    if (!username) next.username = 'Username is required.'
    else if (!/^[A-Za-z0-9_][A-Za-z0-9_.-]{2,31}$/.test(username))
      next.username = 'Use 3-32 letters, numbers, underscores, dots or hyphens.'
    if (!password) next.password = 'Password is required.'
    else if (register && password.length < 8)
      next.password = 'Password is too short (minimum 8 characters).'
    setFields(next)
    return Object.keys(next).length === 0
  }

  async function submit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    if (!validate(form)) return
    try {
      await authenticate(register ? '/api/auth/register' : '/api/auth/login', {
        ...(register ? { email: String(form.get('email')) } : {}),
        username: String(form.get('username')).trim(),
        password: String(form.get('password')),
      })
      navigate('/')
      window.location.reload()
    } catch (e) {
      const message = e instanceof Error ? e.message : 'Authentication failed'
      if (message.toLowerCase().includes('email'))
        setFields((old) => ({ ...old, email: message }))
      else if (message.toLowerCase().includes('username'))
        setFields((old) => ({ ...old, username: message }))
      else if (message.toLowerCase().includes('password'))
        setFields((old) => ({ ...old, password: message }))
      else setError(message)
    }
  }

  return (
    <Stack component="section" spacing={3} sx={{ maxWidth: 440, mx: 'auto' }}>
      <div>
        <Typography variant="h4" component="h1" gutterBottom>
          {register ? 'Create account' : 'Log in'}
        </Typography>
        <Typography color="text.secondary">
          {register ? 'Join your local marketplace.' : 'Welcome back.'}
        </Typography>
      </div>
      <Stack component="form" spacing={2} onSubmit={submit} noValidate>
        {register && (
          <TextField
            name="email"
            label="Email"
            type="email"
            error={Boolean(fields.email)}
            helperText={fields.email}
            autoComplete="email"
          />
        )}
        <TextField
          name="username"
          label="Username"
          error={Boolean(fields.username)}
          helperText={fields.username}
          autoComplete="username"
        />
        <TextField
          name="password"
          label="Password"
          type="password"
          error={Boolean(fields.password)}
          helperText={fields.password}
          autoComplete={register ? 'new-password' : 'current-password'}
        />
        {error && <Alert severity="error">{error}</Alert>}
        <Button variant="contained" size="large" type="submit">
          {register ? 'Register' : 'Log in'}
        </Button>
      </Stack>
      <Typography color="text.secondary">
        {register ? 'Already have an account?' : 'Need an account?'}{' '}
        <MuiLink
          component={Link}
          to={register ? '/login' : '/register'}
          color="primary"
          underline="hover"
        >
          {register ? 'Log in' : 'Register'}
        </MuiLink>
      </Typography>
      {!register && (
        <Button component="a" href="/auth/login" variant="outlined">
          Continue with Google
        </Button>
      )}
    </Stack>
  )
}
