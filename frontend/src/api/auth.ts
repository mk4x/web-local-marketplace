export type CurrentUser = {
  id: string
  email: string
  displayName: string
}

export async function getCurrentUser(): Promise<CurrentUser | null> {
  const response = await fetch('/api/me')

  if (response.status === 401) return null
  if (!response.ok) throw new Error('Could not load the current user')

  return response.json()
}
