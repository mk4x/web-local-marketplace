import { request } from 'graphql-request'
import { createClient } from 'graphql-ws'

const url = window.location.origin + '/graphql'

// one socket for the whole app, it connects on the first subscribe
export const socket = createClient({
  url: url.replace(/^http/, 'ws'),
  retryAttempts: Infinity,
  shouldRetry: () => true,
})

export type Message = {
  id: string
  senderId: string
  conversationId: string
  body: string
  createdAt: string
}

export type ListingStatus =
  | 'draft'
  | 'active'
  | 'reserved'
  | 'sold'
  | 'expired'
  | 'removed'

export type Review = {
  conversationId: string
  reviewerId: string
  thumbsUp: boolean
  createdAt: string
}

export type Conversation = {
  id: string
  listing: {
    id: string
    title: string
    kind: string
    price: string | null
    imageUrls: string[]
    status: ListingStatus
  }
  buyer: { id: string; displayName: string; avatarUrl: string | null }
  seller: { id: string; displayName: string; avatarUrl: string | null }
  lastMessage: Message | null
  otherLastReadAt: string | null
  unreadCount: number
  myReview: Review | null
}

const message = `id senderId conversationId body createdAt`
const review = `conversationId reviewerId thumbsUp createdAt`
const conversation = `id listing { id title kind price imageUrls status } buyer { id displayName avatarUrl } seller { id displayName avatarUrl } lastMessage { ${message} } otherLastReadAt unreadCount myReview { ${review} }`

export async function getConversations(userId: string) {
  const data = await request<{ conversations: Conversation[] }>(
    url,
    `query ($userId: ID!) { conversations(userId: $userId) { ${conversation} } }`,
    { userId },
  )
  return data.conversations
}

export const MESSAGE_PAGE = 50

export async function getMessages(conversationId: string, before?: string) {
  const data = await request<{ conversation: { messages: Message[] } | null }>(
    url,
    `query ($id: ID!, $limit: Int, $before: ID) {
      conversation(id: $id) { messages(limit: $limit, before: $before) { ${message} } }
    }`,
    { id: conversationId, limit: MESSAGE_PAGE, before },
  )
  return data.conversation?.messages ?? []
}

export async function startConversation(listingId: string, body: string) {
  const data = await request<{ startConversation: { id: string } }>(
    url,
    `mutation ($listingId: ID!, $body: String!) {
      startConversation(listingId: $listingId, body: $body) { id }
    }`,
    { listingId, body },
  )
  return data.startConversation.id
}

export async function sendMessage(
  conversationId: string,
  senderId: string,
  body: string,
) {
  const data = await request<{ sendMessage: Message }>(
    url,
    `mutation ($conversationId: ID!, $senderId: ID!, $body: String!) {
      sendMessage(conversationId: $conversationId, senderId: $senderId, body: $body) { ${message} }
    }`,
    { conversationId, senderId, body },
  )
  return data.sendMessage
}

export async function submitReview(conversationId: string, thumbsUp: boolean) {
  const data = await request<{ submitReview: Review }>(
    url,
    `mutation ($conversationId: ID!, $thumbsUp: Boolean!) {
      submitReview(conversationId: $conversationId, thumbsUp: $thumbsUp) { ${review} }
    }`,
    { conversationId, thumbsUp },
  )
  return data.submitReview
}

// calls onMessage for every new message in my conversations, returns a function that stops it
export function subscribeMessages(
  userId: string,
  onMessage: (m: Message) => void,
) {
  return socket.subscribe<{ messageAdded: Message }>(
    {
      query: `subscription ($userId: ID!) { messageAdded(userId: $userId) { ${message} } }`,
      variables: { userId },
    },
    {
      next: (result) => result.data && onMessage(result.data.messageAdded),
      error: console.error,
      complete: () => {},
    },
  )
}

// the message is read, tell other over socket
export async function markRead(conversationId: string) {
  await request(
    url,
    `mutation ($conversationId: ID!) { markRead(conversationId: $conversationId) { id } }`,
    { conversationId },
  )
}

export function subscribeReads(
  userId: string,
  onRead: (c: { id: string; otherLastReadAt: string | null }) => void,
) {
  return socket.subscribe<{
    conversationRead: { id: string; otherLastReadAt: string | null }
  }>(
    {
      query: `subscription ($userId: ID!) { conversationRead(userId: $userId) { id otherLastReadAt } }`,
      variables: { userId },
    },
    {
      next: (result) => result.data && onRead(result.data.conversationRead),
      error: console.error,
      complete: () => {},
    },
  )
}

export type Reputation = {
  up: number
  down: number
  total: number
  percent: number | null
}

export async function getReputation(userId: string) {
  const data = await request<{ reputation: Reputation }>(
    url,
    `query ($userId: ID!) { reputation(userId: $userId) { up down total percent } }`,
    { userId },
  )
  return data.reputation
}
