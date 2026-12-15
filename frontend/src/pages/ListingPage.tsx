import { Link, useLocation, useNavigate, useParams } from 'react-router'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import {
  Alert,
  Box,
  Breadcrumbs,
  Card,
  CardContent,
  Chip,
  Divider,
  Button,
  ImageList,
  ImageListItem,
  Paper,
  Stack,
  Skeleton,
  TextField,
  Typography,
} from '@mui/material'
import {
  editListing,
  getListing,
  recordListingInteraction,
} from '../api/listings'
import { useEffect, useRef, useState } from 'react'
import { getConversations, startConversation } from '../api/chat'
import { useCurrentUser } from '../hooks/useMarketplaceQueries'
import { GoogleLocationMap } from '../components/GoogleLocationPicker'
import EditListingPage from './EditListingPage'
import UserReference from '../components/UserReference'

export default function ListingPage() {
  const { id } = useParams()
  const qc = useQueryClient()
  const { data, isPending, error } = useQuery({
    queryKey: ['listing', id],
    queryFn: () => getListing(id!),
  })
  const [text, setText] = useState('')
  const [editing, setEditing] = useState(false)
  const [soldBusy, setSoldBusy] = useState(false)
  const navigate = useNavigate()
  const location = useLocation()
  const navigationState = location.state as {
    from?: string
    conversationId?: string
  } | null
  const fromMessages = navigationState?.from === 'messages'
  const fromMyListings = navigationState?.from === 'my-listings'
  const backPath = fromMessages
    ? navigationState.conversationId
      ? `/messages/${navigationState.conversationId}`
      : '/messages'
    : fromMyListings
      ? '/my-listings'
      : `/${location.search}`
  const { data: user } = useCurrentUser()
  const ME = user?.id
  const viewedListing = useRef<string | null>(null)
  useEffect(() => {
    if (!ME || !data) return
    const viewKey = `${ME}:${data.id}`
    if (viewedListing.current === viewKey) return
    viewedListing.current = viewKey
    void recordListingInteraction({
      type: 'view',
      listingId: data.id,
    }).catch(console.error)
  }, [ME, data])
  // if you already have a chat for this listing, dont show the box again
  const { data: convs } = useQuery({
    queryKey: ['conversations', ME],
    queryFn: () => getConversations(ME!),
    enabled: !!ME,
  })
  const chat = convs?.find((c) => c.listing.id === id)

  async function markSold() {
    if (!data || !ME || soldBusy) return
    setSoldBusy(true)
    try {
      await editListing({
        listingId: data.id,
        sellerId: ME,
        expectedVersion: data.version,
        reason: 'Marked as sold',
        status: 'sold',
      })
      await qc.invalidateQueries({ queryKey: ['listing', id] })
      await qc.invalidateQueries({ queryKey: ['conversations', ME] })
      await qc.invalidateQueries({ queryKey: ['my-listings'] })
    } catch (e) {
      console.error(e)
    } finally {
      setSoldBusy(false)
    }
  }

  if (isPending) {
    return (
      <Stack spacing={2}>
        <Skeleton variant="rounded" animation="wave" height={360} />
        <Skeleton variant="text" animation="wave" width="55%" height={54} />
        <Skeleton variant="text" animation="wave" width="30%" height={42} />
        <Skeleton variant="rounded" animation="wave" height={120} />
      </Stack>
    )
  }
  if (error)
    return <Typography color="error">Could not load this listing.</Typography>
  if (!data) return <Typography>Listing not found</Typography>

  const categoryParts = data.category.split('.').filter(Boolean)
  return (
    <Box sx={{ maxWidth: 1100, mx: 'auto' }}>
      <Button onClick={() => navigate(backPath)} sx={{ mb: 2 }}>
        {fromMessages
          ? 'Back to messages'
          : fromMyListings
            ? 'Back to my listings'
            : 'Back to browse'}
      </Button>
      {data.status !== 'active' && (
        <Alert
          severity={
            data.status === 'reserved'
              ? 'warning'
              : data.status === 'sold'
                ? 'error'
                : 'info'
          }
          sx={{ mb: 3, textTransform: 'capitalize' }}
        >
          This listing is {data.status}.
        </Alert>
      )}
      <Stack spacing={3}>
        {data.imageUrls.length > 0 ? (
          <ImageList
            cols={2}
            gap={12}
            sx={{ m: 0, borderRadius: 2, overflow: 'hidden' }}
          >
            {data.imageUrls.map((url) => (
              <ImageListItem
                key={url}
                sx={{
                  bgcolor: 'action.hover',
                  borderRadius: 2,
                  overflow: 'hidden',
                }}
              >
                <img
                  src={`/images/${url}`}
                  alt={data.title}
                  loading="lazy"
                  className="block h-[360px] w-full object-cover"
                />
              </ImageListItem>
            ))}
          </ImageList>
        ) : (
          <Paper
            sx={{
              height: 360,
              display: 'grid',
              placeItems: 'center',
              bgcolor: 'action.hover',
            }}
          >
            <Typography color="text.secondary">
              No photo for this listing
            </Typography>
          </Paper>
        )}
        <Stack spacing={3}>
          <Stack spacing={2} sx={{ minWidth: 0 }}>
            <Stack
              direction="row"
              spacing={1}
              sx={{ flexWrap: 'wrap', gap: 1, alignItems: 'center' }}
            >
              {ME && data.sellerId === ME && (
                <>
                  <Button variant="outlined" onClick={() => setEditing(true)}>
                    Edit listing
                  </Button>
                  {data.status === 'active' && (
                    <Button
                      variant="contained"
                      color="success"
                      disabled={soldBusy}
                      onClick={markSold}
                    >
                      {soldBusy ? 'Marking...' : 'Mark as sold'}
                    </Button>
                  )}
                </>
              )}
              <Chip label={data.kind} color="primary" />
              <Chip label={data.status} variant="outlined" />
            </Stack>
            <Typography variant="h3" component="h1">
              {data.title}
            </Typography>
            <Typography variant="h4" color="primary.main">
              {data.kind === 'free'
                ? 'Free'
                : data.kind === 'trade'
                  ? 'Trade'
                  : data.kind === 'wanted'
                    ? data.price
                      ? `Max price: ${data.price} kr`
                      : 'No maximum price'
                    : data.price
                      ? `${data.price} kr`
                      : 'Price on request'}
            </Typography>
            <Divider />
            <Breadcrumbs aria-label="Listing category">
              {categoryParts.map((part) => (
                <Typography
                  key={part}
                  color="text.secondary"
                  sx={{ textTransform: 'capitalize' }}
                >
                  {part.replaceAll('_', ' ')}
                </Typography>
              ))}
            </Breadcrumbs>
            <Typography variant="h6">Description</Typography>
            <Typography sx={{ whiteSpace: 'pre-wrap' }}>
              {data.description || 'No description provided.'}
            </Typography>
            <Stack spacing={0.5}>
              <Typography color="text.secondary" variant="body2">
                Listed by
              </Typography>
              <UserReference
                id={data.sellerId}
                displayName={data.seller?.displayName ?? data.sellerName}
                avatarUrl={data.seller?.avatarUrl}
              />
            </Stack>
            {ME && data.sellerId !== ME && !chat && (
              <Stack
                component="form"
                direction="row"
                spacing={1}
                onSubmit={async (e) => {
                  e.preventDefault()
                  if (!text) return
                  // go straight to the new chat
                  const chatId = await startConversation(data.id, text)
                  navigate(`/messages/${chatId}`)
                }}
              >
                <TextField
                  size="small"
                  fullWidth
                  placeholder="Write to the seller"
                  value={text}
                  onChange={(e) => setText(e.target.value)}
                />
                <Button type="submit" variant="contained">
                  Send
                </Button>
              </Stack>
            )}
            {chat && (
              <Button
                component={Link}
                to={`/messages/${chat.id}`}
                variant="outlined"
              >
                Open your chat with the seller
              </Button>
            )}
          </Stack>
          <Card>
            <CardContent>
              <Stack spacing={2}>
                <Typography variant="h6">Item location</Typography>
                {data.lat !== null && data.lon !== null ? (
                  <>
                    <GoogleLocationMap
                      value={{ lat: data.lat, lng: data.lon }}
                    />
                    <Typography variant="caption" color="text.secondary">
                      Approximate location: {data.lat.toFixed(5)},{' '}
                      {data.lon.toFixed(5)}
                    </Typography>
                  </>
                ) : (
                  <Typography color="text.secondary">
                    Location unavailable.
                  </Typography>
                )}
              </Stack>
            </CardContent>
          </Card>
        </Stack>
      </Stack>

      <EditListingPage
        user={user ?? null}
        open={editing}
        listingId={id ?? null}
        onClose={() => {
          setEditing(false)
          qc.invalidateQueries({ queryKey: ['listing', id] })
          qc.invalidateQueries({ queryKey: ['my-listings'] })
        }}
      />
    </Box>
  )
}
