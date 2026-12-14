import { GraphQLClient } from 'graphql-request'

const url = window.location.origin + '/graphql'
const client = new GraphQLClient(url, { credentials: 'same-origin' })

export async function getUser(userId: string) {
  const data = await client.request<{ user: UserDetail | null }>(
    `query ($userId: ID!) {
    user(id: $userId) {
      id version email displayName phone bio avatarUrl locale lon lat
    }
  }`,
    { userId },
  )
  return data.user
}

export async function editProfile(input: ProfileEdit) {
  if (!input.userId || !input.expectedVersion) {
    throw new Error('Your profile is still loading. Please try again.')
  }
  const data = await client.request<{ editProfile: UserDetail | null }>(
    `mutation ($input: ProfileEditInput!) {
      editProfile(input: $input) {
        id version email displayName phone bio avatarUrl locale lon lat
      }
    }`,
    { input },
  )
  return data.editProfile
}

export type UserDetail = {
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
}

export type ProfileEdit = {
  userId: string
  expectedVersion: number
  displayName?: string
  phone?: string
  bio?: string
  avatarUrl?: string
  removeAvatar?: boolean
  email?: string
  password?: string
  locale?: string
  lon?: number
  lat?: number
  clearLocation?: boolean
}
