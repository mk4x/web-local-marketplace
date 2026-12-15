export type CurrentUser = {
  id: string
  version: number
  email: string
  displayName: string
  phone: string | null
  bio: string | null
  avatarUrl: string | null
  locale: string
  lon: number | null
  lat: number | null
  isGoogleUser: boolean
}

export async function logout(): Promise<void> {
  await fetch('/api/auth/logout', {
    method: 'POST',
    credentials: 'same-origin',
  })
}

export async function authenticate(
  path: '/api/auth/login' | '/api/auth/register',
  input: Record<string, string>,
): Promise<CurrentUser> {
  const response = await fetch(path, {
    method: 'POST',
    credentials: 'same-origin',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(input),
  })
  let body
  try {
    body = await response.json()
  } catch {
    body = {}
  }
  if (!response.ok) throw new Error(body.error ?? 'Authentication failed')
  return body.user
}

export async function getCurrentUser(): Promise<CurrentUser | null> {
  const response = await fetch('/api/me', { credentials: 'same-origin' })

  if (response.status === 401) return null
  if (!response.ok) throw new Error('Could not load the current user')

  const body = await response.json()
  return body.user ?? body
}
