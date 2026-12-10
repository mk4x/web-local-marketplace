export type CurrentUser = {
  id: string
  email: string
  displayName: string
}

const tokenKey = 'marketplace-jwt'

export async function logout(): Promise<void> {
  await fetch('/api/auth/logout', {
    method: 'POST',
    headers: authHeaders(),
  })
  localStorage.removeItem(tokenKey)
}

export function authHeaders(): Record<string, string> {
  const token = localStorage.getItem(tokenKey)
  return token ? { Authorization: `Bearer ${token}` } : {}
}

export async function authenticate(
  path: '/api/auth/login' | '/api/auth/register',
  input: Record<string, string>,
): Promise<CurrentUser> {
  const response = await fetch(path, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(input),
  })
  const body = await response.json()
  if (!response.ok) throw new Error(body.error ?? 'Authentication failed')
  localStorage.setItem(tokenKey, body.token)
  return body.user
}

export async function getCurrentUser(): Promise<CurrentUser | null> {
  const response = await fetch('/api/me', { headers: authHeaders() })

  if (response.status === 401) return null
  if (!response.ok) throw new Error('Could not load the current user')

  return response.json()
}
