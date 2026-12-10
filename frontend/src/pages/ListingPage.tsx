import { useParams, Link } from 'react-router'
import { useQuery } from '@tanstack/react-query'
import { getListing } from '../api/listings'
import { useState } from 'react'
import { getConversations, startConversation } from '../api/chat'
import { getCurrentUser } from '../api/auth'

export default function ListingPage() {
  const { id } = useParams()

  const { data, isPending, error } = useQuery({
    queryKey: ['listing', id],
    queryFn: () => getListing(id!),
  })

  const [text, setText] = useState('')
  const [sent, setSent] = useState(false)
  const { data: user } = useQuery({
    queryKey: ['current-user'],
    queryFn: getCurrentUser,
  })
  const ME = user?.id
  // if you already have a chat for this listing, dont show the box again
  const { data: convs } = useQuery({
    queryKey: ['conversations', ME],
    queryFn: () => getConversations(ME!),
    enabled: !!ME,
  })
  const hasChat = sent || convs?.some((c) => c.listing.id === id)

  if (isPending) return <p>Loading...</p>
  if (error) return <p>{error.message}</p>
  if (!data) return <p>Listing not found</p>

  return (
    <div className="mx-auto flex max-w-2xl flex-col gap-4">
      <Link to="/" className="text-sm text-blue-600">
        Back
      </Link>

      {data.imageUrls.length > 0 ? (
        <div className="grid grid-cols-2 gap-4">
          {data.imageUrls.map((url) => (
            <img
              key={url}
              src={'/images/' + url}
              alt={data.title}
              className="h-64 w-full rounded object-contain bg-gray-100"
            />
          ))}
        </div>
      ) : (
        <div className="h-64 rounded bg-gray-200" />
      )}

      <h1 className="text-2xl font-bold">{data.title}</h1>
      <p className="text-xl">{data.price ? data.price + ' kr' : 'Free'}</p>

      <div className="flex gap-2 text-sm">
        <span className="rounded bg-gray-100 px-2 py-1">{data.kind}</span>
        <span className="rounded bg-gray-100 px-2 py-1">{data.status}</span>
        <span className="rounded bg-gray-100 px-2 py-1">{data.category}</span>
      </div>

      <p>{data.description || 'No description'}</p>
      <p className="text-sm text-gray-600">Sold by {data.sellerName}</p>

      {ME && data.sellerId !== ME && !hasChat && (
        <form
          className="flex gap-2"
          onSubmit={async (e) => {
            e.preventDefault()
            if (!text) return
            await startConversation(data.id, ME, text)
            setText('')
            setSent(true)
          }}
        >
          <input
            className="flex-1 rounded border px-2"
            placeholder="Write to the seller"
            value={text}
            onChange={(e) => setText(e.target.value)}
          />
          <button className="cursor-pointer rounded bg-blue-500 px-3 py-2 text-white hover:bg-blue-600">
            Send message
          </button>
        </form>
      )}
      {hasChat && (
        <p className="text-sm text-gray-600">
          You have a chat about this, see Messages
        </p>
      )}
    </div>
  )
}
