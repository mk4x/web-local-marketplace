export type CurrentUser = {
  id: string
  email: string
  displayName: string
}

export async function logout(): Promise<void> {
  await fetch('/api/auth/logout', { method: 'POST' })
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
  return body.user
}

export async function getCurrentUser(): Promise<CurrentUser | null> {
  const response = await fetch('/api/me')

  if (response.status === 401) return null
  if (!response.ok) throw new Error('Could not load the current user')

  return response.json()
}
