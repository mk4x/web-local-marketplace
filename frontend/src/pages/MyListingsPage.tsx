import { useState } from 'react'
import { Link } from 'react-router'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import {
  Box,
  Button,
  Card,
  CardContent,
  CardMedia,
  Chip,
  Stack,
  Skeleton,
  Typography,
  Divider,
} from '@mui/material'
import { getCurrentUser } from '../api/auth'
import { getMyListings } from '../api/listings'
import EditListingPage from './EditListingPage'

export default function MyListingsPage() {
  const qc = useQueryClient()
  const [editingId, setEditingId] = useState<string | null>(null)

  const { data: user } = useQuery({
    queryKey: ['current-user'],
    queryFn: getCurrentUser,
  })
  const ME = user?.id

  const {
    data: listings,
    isPending,
    error,
  } = useQuery({
    queryKey: ['my-listings'],
    queryFn: getMyListings,
    enabled: !!ME,
  })

  if (!ME) {
    return (
      <Stack spacing={2}>
        <Typography variant="h4">My listings</Typography>
        <Typography color="text.secondary">
          Log in to see your listings.
        </Typography>
      </Stack>
    )
  }

  if (isPending) {
    return (
      <Stack spacing={2}>
        {[0, 1, 2].map((i) => (
          <Skeleton key={i} variant="rounded" animation="wave" height={140} />
        ))}
      </Stack>
    )
  }
  if (error) return <Typography color="error">{error.message}</Typography>

  const mine = listings ?? []

  if (mine.length === 0) {
    return (
      <Stack spacing={2}>
        <Typography variant="h4">My listings</Typography>
        <Typography color="text.secondary">
          You haven't posted any listings yet.
        </Typography>
      </Stack>
    )
  }

  return (
    <Box sx={{ maxWidth: 1100, mx: 'auto' }}>
      <Stack spacing={2}>
        <Stack
          direction="row"
          sx={{ justifyContent: 'space-between', alignItems: 'center' }}
        >
          <Typography variant="h4">My listings</Typography>
        </Stack>
        <Divider />
        {mine.map((listing) => (
          <Card key={listing.id}>
            <Stack direction="row" spacing={2}>
              {listing.imageUrls.length > 0 ? (
                <CardMedia
                  component="img"
                  src={`/images/${listing.imageUrls[0]}`}
                  alt={listing.title}
                  sx={{ width: 180, height: 140, objectFit: 'cover' }}
                />
              ) : (
                <Box
                  sx={{
                    width: 180,
                    height: 140,
                    bgcolor: 'action.hover',
                    display: 'grid',
                    placeItems: 'center',
                  }}
                >
                  <Typography variant="caption" color="text.secondary">
                    No photo
                  </Typography>
                </Box>
              )}
              <CardContent sx={{ flex: 1 }}>
                <Stack spacing={1}>
                  <Stack direction="row" spacing={1}>
                    <Chip size="small" label={listing.kind} color="primary" />
                    <Chip
                      size="small"
                      label={listing.status}
                      variant="outlined"
                    />
                  </Stack>
                  <Typography
                    variant="h6"
                    component={Link}
                    to={`/listings/${listing.id}`}
                  >
                    {listing.title}
                  </Typography>
                  <Typography variant="body2" color="primary.main">
                    {listing.kind === 'free'
                      ? 'Free'
                      : listing.kind === 'trade'
                        ? 'Trade'
                        : listing.price
                          ? `${listing.price} kr`
                          : 'Price on request'}
                  </Typography>
                  <Stack direction="row" spacing={1}>
                    <Button
                      size="small"
                      component={Link}
                      to={`/listings/${listing.id}`}
                    >
                      View
                    </Button>
                    <Button
                      size="small"
                      onClick={() => setEditingId(listing.id)}
                    >
                      Edit
                    </Button>
                  </Stack>
                </Stack>
              </CardContent>
            </Stack>
          </Card>
        ))}
      </Stack>

      <EditListingPage
        user={user ?? null}
        open={!!editingId}
        listingId={editingId}
        onClose={() => {
          setEditingId(null)
          qc.invalidateQueries({ queryKey: ['my-listings'] })
        }}
      />
    </Box>
  )
}
