import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import {
  useInfiniteQuery,
  useQuery,
  useQueryClient,
} from '@tanstack/react-query'
import { Box, Button, Stack, Skeleton, Typography } from '@mui/material'
import {
  FormControl,
  InputLabel,
  MenuItem,
  Paper,
  Select,
  TextField,
  ToggleButton,
  ToggleButtonGroup,
} from '@mui/material'
import { getCurrentUser } from '../api/auth'
import { getCategories, getMyListings } from '../api/listings'
import CategoryTree from '../components/CategoryTree'
import EditListingPage from './EditListingPage'
import ListingCard from '../components/ListingCard'

const LISTING_PAGE_SIZE = 50
const typeOptions = [
  { value: 'sale', label: 'For sale' },
  { value: 'free', label: 'Free' },
  { value: 'wanted', label: 'Wanted' },
  { value: 'trade', label: 'Trade' },
]
const statusOptions = ['active', 'reserved', 'sold', 'expired']

export default function MyListingsPage() {
  const qc = useQueryClient()
  const [editingId, setEditingId] = useState<string | null>(null)
  const [filters, setFilters] = useState({
    kinds: [] as string[],
    statuses: [] as string[],
    categories: [] as string[],
    minPrice: '',
    maxPrice: '',
    sort: 'newest',
  })

  const { data: user } = useQuery({
    queryKey: ['current-user'],
    queryFn: getCurrentUser,
  })
  const ME = user?.id
  const { data: categories } = useQuery({
    queryKey: ['categories'],
    queryFn: getCategories,
  })

  const {
    data: pages,
    isPending,
    error,
    hasNextPage,
    isFetchingNextPage,
    fetchNextPage,
  } = useInfiniteQuery({
    queryKey: ['my-listings'],
    queryFn: ({ pageParam }) => getMyListings(LISTING_PAGE_SIZE, pageParam),
    initialPageParam: 0,
    getNextPageParam: (lastPage, _, lastPageParam) =>
      lastPage.length < LISTING_PAGE_SIZE
        ? undefined
        : lastPageParam + LISTING_PAGE_SIZE,
    enabled: !!ME,
  })

  const listings = useMemo(() => {
    const seen = new Set<string>()
    return (
      pages?.pages.flat().filter((listing) => {
        if (seen.has(listing.id)) return false
        seen.add(listing.id)
        return true
      }) ?? []
    )
  }, [pages])
  const filteredListings = useMemo(() => {
    const filtered = listings.filter((listing) => {
      if (filters.kinds.length && !filters.kinds.includes(listing.kind)) {
        return false
      }
      if (
        filters.statuses.length &&
        !filters.statuses.includes(listing.status)
      ) {
        return false
      }
      if (
        filters.categories.length &&
        !filters.categories.some((category) =>
          listing.category.startsWith(category),
        )
      ) {
        return false
      }
      const price = listing.price == null ? null : Number(listing.price)
      if (
        filters.minPrice &&
        (price == null || price < Number(filters.minPrice))
      )
        return false
      if (
        filters.maxPrice &&
        (price == null || price > Number(filters.maxPrice))
      )
        return false
      return true
    })
    return filtered.sort((a, b) => {
      if (filters.sort === 'price_asc')
        return Number(a.price ?? Infinity) - Number(b.price ?? Infinity)
      if (filters.sort === 'price_desc')
        return Number(b.price ?? -Infinity) - Number(a.price ?? -Infinity)
      return b.version - a.version
    })
  }, [filters, listings])
  const loadMoreRef = useRef<HTMLDivElement>(null)
  const loadingMoreRef = useRef(false)
  const loadMore = useCallback(() => {
    if (!hasNextPage || loadingMoreRef.current) return
    loadingMoreRef.current = true
    void fetchNextPage().finally(() => {
      loadingMoreRef.current = false
    })
  }, [fetchNextPage, hasNextPage])

  const restoredScroll = useRef(false)
  useEffect(() => {
    function rememberScroll() {
      sessionStorage.setItem('my-listings-scroll', String(window.scrollY))
    }
    window.addEventListener('scroll', rememberScroll, { passive: true })
    return () => window.removeEventListener('scroll', rememberScroll)
  }, [])
  useEffect(() => {
    if (isPending || restoredScroll.current) return
    restoredScroll.current = true
    const saved = Number(sessionStorage.getItem('my-listings-scroll') ?? 0)
    if (saved > 0) requestAnimationFrame(() => window.scrollTo(0, saved))
  }, [isPending])

  useEffect(() => {
    const target = loadMoreRef.current
    if (!target || !hasNextPage) return
    const observer = new IntersectionObserver(
      (entries) => {
        if (entries[0]?.isIntersecting && !loadingMoreRef.current) loadMore()
      },
      { rootMargin: '400px' },
    )
    observer.observe(target)
    return () => observer.disconnect()
  }, [hasNextPage, loadMore])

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
    <Box>
      <Stack spacing={2}>
        <Stack
          direction="row"
          sx={{ justifyContent: 'space-between', alignItems: 'center' }}
        >
          <Typography variant="h4">My listings</Typography>
        </Stack>
        <Stack
          direction={{ xs: 'column', md: 'row' }}
          spacing={3}
          sx={{ alignItems: 'flex-start' }}
        >
          <Paper
            component="section"
            sx={{
              p: 2,
              width: { xs: '100%', md: 360 },
              flexShrink: 0,
              position: 'sticky',
              top: 80,
              zIndex: 1,
            }}
          >
            <Typography variant="h6" gutterBottom>
              Filter and sort
            </Typography>
            <Stack spacing={2}>
              <Stack spacing={0.5}>
                <Typography variant="subtitle2" color="text.secondary">
                  Type
                </Typography>
                <ToggleButtonGroup
                  value={filters.kinds}
                  onChange={(_, kinds: string[]) =>
                    setFilters({ ...filters, kinds })
                  }
                  aria-label="Listing type"
                  sx={{ display: 'flex', flexWrap: 'wrap' }}
                >
                  {typeOptions.map((option) => (
                    <ToggleButton
                      key={option.value}
                      value={option.value}
                      size="small"
                    >
                      {option.label}
                    </ToggleButton>
                  ))}
                </ToggleButtonGroup>
              </Stack>
              <Stack spacing={0.5}>
                <Typography variant="subtitle2" color="text.secondary">
                  Status
                </Typography>
                <ToggleButtonGroup
                  value={filters.statuses}
                  onChange={(_, statuses: string[]) =>
                    setFilters({ ...filters, statuses })
                  }
                  aria-label="Listing status"
                  sx={{ display: 'flex', flexWrap: 'wrap' }}
                >
                  {statusOptions.map((status) => (
                    <ToggleButton key={status} value={status} size="small">
                      {status.charAt(0).toUpperCase() + status.slice(1)}
                    </ToggleButton>
                  ))}
                </ToggleButtonGroup>
              </Stack>
              <Stack direction="row" spacing={1}>
                <TextField
                  label="Minimum price"
                  value={filters.minPrice}
                  onChange={(e) =>
                    /^\d*$/.test(e.target.value) &&
                    setFilters({ ...filters, minPrice: e.target.value })
                  }
                  fullWidth
                />
                <TextField
                  label="Maximum price"
                  value={filters.maxPrice}
                  onChange={(e) =>
                    /^\d*$/.test(e.target.value) &&
                    setFilters({ ...filters, maxPrice: e.target.value })
                  }
                  fullWidth
                />
              </Stack>
              <FormControl fullWidth>
                <InputLabel>Sort by</InputLabel>
                <Select
                  label="Sort by"
                  value={filters.sort}
                  onChange={(e) =>
                    setFilters({ ...filters, sort: e.target.value })
                  }
                >
                  <MenuItem value="newest">Newest</MenuItem>
                  <MenuItem value="price_asc">Price: low to high</MenuItem>
                  <MenuItem value="price_desc">Price: high to low</MenuItem>
                </Select>
              </FormControl>
              <CategoryTree
                categories={categories}
                selectedItems={filters.categories}
                onChange={(categories) =>
                  setFilters({ ...filters, categories })
                }
              />
            </Stack>
          </Paper>
          <Box sx={{ flex: 1, width: '100%' }}>
            {filteredListings.length === 0 ? (
              <Typography color="text.secondary">
                No listings match these filters.
              </Typography>
            ) : (
              <Box
                sx={{
                  display: 'grid',
                  gridTemplateColumns: {
                    xs: '1fr',
                    sm: 'repeat(2, minmax(0, 1fr))',
                    lg: 'repeat(4, minmax(0, 1fr))',
                  },
                  gap: 2,
                }}
              >
                {filteredListings.map((listing) => (
                  <ListingCard
                    key={listing.id}
                    id={listing.id}
                    title={listing.title}
                    kind={listing.kind}
                    price={listing.price}
                    distanceM={0}
                    thumbnail={listing.imageUrls[0] ?? null}
                    status={listing.status}
                    showDistance={false}
                    onEdit={() => setEditingId(listing.id)}
                    navigationFrom="my-listings"
                  />
                ))}
              </Box>
            )}
          </Box>
        </Stack>
        <Box ref={loadMoreRef} sx={{ height: 1 }} aria-hidden="true" />
        {hasNextPage && (
          <Button
            onClick={loadMore}
            disabled={isFetchingNextPage}
            sx={{ display: 'block', mx: 'auto' }}
          >
            Load more listings
          </Button>
        )}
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
