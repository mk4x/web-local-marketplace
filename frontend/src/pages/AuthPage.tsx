import { useRef, useState } from 'react'
import type { SubmitEvent } from 'react'
import { Link, useLocation, useNavigate } from 'react-router'
import {
  Button,
  CircularProgress,
  Link as MuiLink,
  Stack,
  TextField,
  Typography,
} from '@mui/material'
import { authenticate } from '../api/auth'

type Fields = { email?: string; username?: string; password?: string }

export default function AuthPage() {
  const register = useLocation().pathname === '/register'
  const navigate = useNavigate()
  const [values, setValues] = useState({
    email: '',
    username: '',
    password: '',
  })
  const [fields, setFields] = useState<Fields>({})
  const [hasSubmitted, setHasSubmitted] = useState(false)
  const [submitState, setSubmitState] = useState<'idle' | 'sent'>('idle')
  const [showSubmitProgress, setShowSubmitProgress] = useState(false)
  const submitCleanupRef = useRef<(() => void) | null>(null)

  function validationErrors(nextValues: typeof values) {
    const email = nextValues.email.trim()
    const username = nextValues.username.trim()
    const password = nextValues.password
    const next: Fields = {}
    if (register && (!email || !/^\S+@\S+\.\S+$/.test(email)))
      next.email = 'Enter a valid email address.'
    if (!username) next.username = 'Username is required.'
    else if (!/^[A-Za-z0-9_][A-Za-z0-9_.-]{2,31}$/.test(username))
      next.username = 'Use 3-32 letters, numbers, underscores, dots or hyphens.'
    if (!password) next.password = 'Password is required.'
    else if (register && password.length < 8)
      next.password = 'Password is too short (minimum 8 characters).'
    return next
  }

  function validate(nextValues: typeof values) {
    const next = validationErrors(nextValues)
    setFields(next)
    return next
  }

  async function submit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault()
    setHasSubmitted(true)
    const validationErrors = validate(values)
    if (Object.keys(validationErrors).length > 0) return

    submitCleanupRef.current?.()
    setSubmitState('sent')
    setShowSubmitProgress(false)
    let requestInFlight = false
    let completed = false
    const progressTimer = window.setTimeout(
      () => setShowSubmitProgress(true),
      2000,
    )

    async function attemptAuthentication() {
      if (requestInFlight || completed) return
      requestInFlight = true
      try {
        await authenticate(
          register ? '/api/auth/register' : '/api/auth/login',
          {
            ...(register ? { email: values.email.trim() } : {}),
            username: values.username.trim(),
            password: values.password,
          },
        )
        completed = true
        cleanup()
        navigate('/')
        window.location.reload()
      } catch (error) {
        requestInFlight = false
        if (!navigator.onLine) return
        cleanup()
        setShowSubmitProgress(false)
        setSubmitState('idle')
        const message =
          error instanceof Error ? error.message : 'Authentication failed'
        const field = message.toLowerCase().includes('email')
          ? 'email'
          : message.toLowerCase().includes('username')
            ? 'username'
            : 'password'
        setFields((old) => ({ ...old, [field]: message }))
      }
    }

    function cleanup() {
      window.clearTimeout(progressTimer)
      window.removeEventListener('online', attemptAuthentication)
      submitCleanupRef.current = null
    }

    window.addEventListener('online', attemptAuthentication)
    submitCleanupRef.current = cleanup
    void attemptAuthentication()
  }

  const liveErrors = validationErrors(values)
  const currentErrors = {
    email:
      fields.email ??
      (hasSubmitted || values.email ? liveErrors.email : undefined),
    username:
      fields.username ??
      (hasSubmitted || values.username ? liveErrors.username : undefined),
    password:
      fields.password ??
      (hasSubmitted || values.password ? liveErrors.password : undefined),
  }
  const canSubmit = Object.keys(validationErrors(values)).length === 0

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
            value={values.email}
            error={Boolean(currentErrors.email)}
            helperText={currentErrors.email}
            onChange={(event) => {
              const next = { ...values, email: event.target.value }
              setValues(next)
              if (hasSubmitted) setFields(validate(next))
            }}
            autoComplete="email"
          />
        )}
        <TextField
          name="username"
          label="Username"
          value={values.username}
          error={Boolean(currentErrors.username)}
          helperText={currentErrors.username}
          onChange={(event) => {
            const next = { ...values, username: event.target.value }
            setValues(next)
            if (hasSubmitted) setFields(validate(next))
          }}
          autoComplete="username"
        />
        <TextField
          name="password"
          label="Password"
          type="password"
          value={values.password}
          error={Boolean(currentErrors.password)}
          helperText={currentErrors.password}
          onChange={(event) => {
            const next = { ...values, password: event.target.value }
            setValues(next)
            if (hasSubmitted) setFields(validate(next))
          }}
          autoComplete={register ? 'new-password' : 'current-password'}
        />
        <Button
          variant="contained"
          size="large"
          type="submit"
          disabled={!canSubmit || submitState !== 'idle'}
          startIcon={
            showSubmitProgress ? (
              <CircularProgress color="inherit" size={18} />
            ) : undefined
          }
        >
          {submitState === 'sent'
            ? register
              ? 'Registering'
              : 'Logging in'
            : register
              ? 'Register'
              : 'Log in'}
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
