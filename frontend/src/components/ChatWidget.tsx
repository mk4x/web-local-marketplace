import { useEffect, useState } from 'react'
import { Link } from 'react-router'
import {
  type Conversation,
  getConversations,
  getMessages,
  type Message,
  sendMessage,
  subscribeMessages,
} from '../api/chat'
import { useQuery } from '@tanstack/react-query'
import { getCurrentUser } from '../api/auth'

export default function ChatWidget() {
  const [open, setOpen] = useState(false)
  const [conversations, setConversations] = useState<Conversation[]>([])
  const [current, setCurrent] = useState<Conversation>()
  const [messages, setMessages] = useState<Message[]>([])
  const [text, setText] = useState('')
  // logged in user, same query as App so it's cached
  const { data: user } = useQuery({
    queryKey: ['current-user'],
    queryFn: getCurrentUser,
  })
  const ME = user?.id ?? ''

  useEffect(() => {
    if (ME) getConversations(ME).then(setConversations)
  }, [ME])

  useEffect(() => {
    if (current) getMessages(current.id).then(setMessages)
  }, [current])

  // new message: reload the list, and add it if that chat is open
  useEffect(() => {
    if (!ME) return
    return subscribeMessages(ME, (m) => {
      getConversations(ME).then(setConversations)
      if (m.conversationId === current?.id) setMessages((old) => [...old, m])
    })
  }, [current, ME])

  if (!ME) return null // not logged in, no chat

  if (!open) {
    return (
      <button
        className="fixed right-6 bottom-6 cursor-pointer rounded-full bg-blue-500 p-3 shadow-lg hover:bg-blue-600"
        onClick={() => setOpen(true)}
      >
        <img src="/chat.png" alt="Messages" className="h-8 w-8" />
      </button>
    )
  }

  return (
    <div className="fixed right-6 bottom-6 w-80 rounded-xl border bg-white p-3 shadow-lg">
      <div className="flex justify-between text-sm text-gray-500">
        {current ? (
          <button
            className="cursor-pointer hover:text-black"
            onClick={() => setCurrent(undefined)}
          >
            ← Back
          </button>
        ) : (
          <span className="font-bold text-black">Messages</span>
        )}
        <button
          className="cursor-pointer hover:text-black"
          onClick={() => setOpen(false)}
        >
          ✕
        </button>
      </div>

      {!current &&
        conversations.map((c) => (
          <button
            key={c.id}
            className="flex w-full cursor-pointer items-center gap-2 border-b p-2 text-left hover:bg-gray-100"
            onClick={() => setCurrent(c)}
          >
            <Picture listing={c.listing} />
            <div className="min-w-0 flex-1">
              <p className="truncate font-bold">{c.listing.title}</p>
              <p className="text-sm text-gray-500">
                {(c.buyer.id === ME ? c.seller : c.buyer).displayName}
              </p>
            </div>
            <p className="max-w-24 truncate text-sm text-gray-500">
              {c.lastMessage?.body}
            </p>
          </button>
        ))}

      {current && (
        <div>
          <Link
            to={`/listings/${current.listing.id}`}
            className="flex items-center gap-2 border-b py-2 font-bold hover:underline"
          >
            <Picture listing={current.listing} />
            {current.listing.title}
          </Link>
          <div className="flex max-h-80 flex-col gap-1 overflow-y-auto py-2">
            {messages.map((m) => (
              <p
                key={m.id}
                className={`rounded-lg px-3 py-1 ${m.senderId === ME ? 'self-end bg-blue-500 text-white' : 'self-start bg-gray-100'}`}
              >
                {m.body}
              </p>
            ))}
          </div>
          <form
            className="flex gap-2"
            onSubmit={(e) => {
              e.preventDefault()
              if (text) sendMessage(current.id, ME, text)
              setText('')
            }}
          >
            <input
              className="flex-1 rounded border px-2 py-1"
              value={text}
              onChange={(e) => setText(e.target.value)}
            />
            <button className="cursor-pointer rounded bg-blue-500 px-3 py-1 text-white hover:bg-blue-600">
              Send
            </button>
          </form>
        </div>
      )}
    </div>
  )
}

// first picture of the listing, gray box if it has none
function Picture({ listing }: { listing: Conversation['listing'] }) {
  const url = listing.imageUrls?.[0]
  if (!url) return <div className="h-10 w-10 shrink-0 rounded bg-gray-200" />
  return (
    <img
      src={'/images/' + url}
      className="h-10 w-10 shrink-0 rounded object-cover"
    />
  )
}
