import { request } from 'graphql-request'
import { authHeaders } from './auth'

const url = window.location.origin + '/graphql'

export async function getUser(userId: string) {
  const data = await request<{ user: UserDetail | null }>(
    url,
    `query ($userId: ID!) {
    user(id: $userId) {
      id version email displayName phone bio
    }
  }`,
    { userId },
    authHeaders(),
  )
  return data.user
}

export async function editProfile(input: ProfileEdit) {
  const data = await request<{ editProfile: UserDetail | null }>(
    url,
    `mutation ($input: ProfileEditInput!) {
      editProfile(input: $input) { id version displayName phone bio avatarUrl }
    }`,
    { input },
    authHeaders(),
  )
  return data.editProfile
}

export type UserDetail = {
  id: string
  version: number
  email: string
  displayName: string
  phone: string
  bio: string
  // avatarUrl: string
}

export type ProfileEdit = {
  userId: string
  expectedVersion: number
  displayName?: string
  phone?: string
  bio?: string
}
