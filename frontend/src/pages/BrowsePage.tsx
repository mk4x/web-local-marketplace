import {
  useInfiniteQuery,
  useQuery,
  useQueryClient,
  type InfiniteData,
} from '@tanstack/react-query'
import {
  Alert,
  Box,
  Button,
  FormControl,
  InputLabel,
  MenuItem,
  Paper,
  Select,
  Skeleton,
  Stack,
  TextField,
  ToggleButton,
  ToggleButtonGroup,
  SpeedDial,
  SpeedDialIcon,
  Typography,
} from '@mui/material'
import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { useSearchParams } from 'react-router'
import {
  getCategories,
  type Listing,
  matchesSearch,
  recordListingInteraction,
  type NewListingEvent,
  searchListings,
  subscribeListings,
  toHit,
} from '../api/listings'
import CategoryTree from '../components/CategoryTree'
import CreateListingPage from './CreateListingPage'
import ListingCard from '../components/ListingCard'
import type { CurrentUser } from '../api/auth'

type Props = { search: string; user: CurrentUser | null }
type FilterState = Parameters<typeof searchListings>[1]
const LISTING_PAGE_SIZE = 50

const typeOptions = [
  { value: 'sale', label: 'For sale' },
  { value: 'free', label: 'Free' },
  { value: 'wanted', label: 'Wanted' },
  { value: 'trade', label: 'Trade' },
]

export default function BrowsePage({ search, user }: Props) {
  const [createOpen, setCreateOpen] = useState(false)
  const [params, setParams] = useSearchParams()
  useEffect(() => {
    const root = document.documentElement
    root.classList.add('browse-scrollbar-hidden')
    return () => root.classList.remove('browse-scrollbar-hidden')
  }, [])
  // useMemo so filters only changes when the url does (for socket)
  const filters: FilterState = useMemo(
    () => ({
      kinds: params.getAll('type'),
      categories: params.getAll('category'),
      minPrice: params.get('minPrice') ?? '',
      maxPrice: params.get('maxPrice') ?? '',
      sort: (params.get('sort') as FilterState['sort']) || 'relevance',
    }),
    [params],
  )
  const [location, setLocation] = useState({ lon: 10.39, lat: 55.4 })
  const [locationMessage, setLocationMessage] = useState('')
  useEffect(() => {
    if (!navigator.geolocation) {
      setLocationMessage('Showing listings near the default location.')
      return
    }
    navigator.geolocation.getCurrentPosition(
      (position) =>
        setLocation({
          lon: position.coords.longitude,
          lat: position.coords.latitude,
        }),
      () =>
        setLocationMessage(
          'Location permission was not available; showing listings near ' +
            'the default location.',
        ),
      { timeout: 8000 },
    )
  }, [])
  const {
    data: pages,
    isPending,
    error,
    hasNextPage,
    isFetchingNextPage,
    fetchNextPage,
  } = useInfiniteQuery({
    queryKey: ['listings', search, filters, location, user?.id ?? null],
    queryFn: ({ pageParam }) =>
      searchListings(
        search,
        filters,
        location,
        pageParam,
        LISTING_PAGE_SIZE,
        !!user,
      ),
    initialPageParam: 0,
    getNextPageParam: (lastPage, _, lastPageParam) =>
      lastPage.length < LISTING_PAGE_SIZE
        ? undefined
        : lastPageParam + LISTING_PAGE_SIZE,
    staleTime: 5 * 60 * 1000,
    refetchOnMount: false,
    refetchOnWindowFocus: false,
  })
  const data = useMemo(() => {
    const seen = new Set<string>()
    return (
      pages?.pages.flat().filter((listing) => {
        if (seen.has(listing.id)) return false
        seen.add(listing.id)
        return true
      }) ?? []
    )
  }, [pages])
  const loadMoreRef = useRef<HTMLDivElement>(null)
  const loadingMoreRef = useRef(false)
  const loadMore = useCallback(() => {
    if (!hasNextPage || loadingMoreRef.current) return
    loadingMoreRef.current = true
    void fetchNextPage().finally(() => {
      loadingMoreRef.current = false
    })
  }, [fetchNextPage, hasNextPage])

  useEffect(() => {
    const target = loadMoreRef.current
    if (!target || !hasNextPage) return
    const observer = new IntersectionObserver(
      (entries) => {
        if (entries[0]?.isIntersecting && !loadingMoreRef.current) {
          loadMore()
        }
      },
      { rootMargin: '400px' },
    )
    observer.observe(target)
    return () => observer.disconnect()
  }, [hasNextPage, loadMore])
  const { data: categories } = useQuery({
    queryKey: ['categories'],
    queryFn: getCategories,
  })

  useEffect(() => {
    if (!user) return
    void recordListingInteraction({
      type: 'search',
      ...(search ? { text: search } : {}),
      ...(filters.categories[0] ? { category: filters.categories[0] } : {}),
      ...(filters.kinds.length === 1 ? { kind: filters.kinds[0] } : {}),
      ...(filters.minPrice ? { minPrice: filters.minPrice } : {}),
      ...(filters.maxPrice ? { maxPrice: filters.maxPrice } : {}),
    }).catch(console.error)
  }, [filters, search, user])

  const impressedIds = useRef(new Set<string>())
  useEffect(() => {
    impressedIds.current.clear()
  }, [user?.id])
  useEffect(() => {
    if (!user) return
    for (const listing of data) {
      if (impressedIds.current.has(listing.id)) continue
      impressedIds.current.add(listing.id)
      void recordListingInteraction({
        type: 'impression',
        listingId: listing.id,
      }).catch(console.error)
    }
  }, [data, user])

  const queryClient = useQueryClient()
  useEffect(() => {
    // on price or distance sort it would not belong on top, so those
    // lists just get it next time they load
    const newestFirst =
      filters.sort === 'newest' || filters.sort === 'relevance'
    if (!newestFirst) return

    function addToList(listing: NewListingEvent) {
      if (!matchesSearch(listing, search, filters)) return

      const key = ['listings', search, filters, location, user?.id ?? null]
      const cached = queryClient.getQueryData<InfiniteData<Listing[]>>(key)
      if (
        !cached ||
        cached.pages.some((page) => page.some((l) => l.id === listing.id))
      )
        return

      queryClient.setQueryData<InfiniteData<Listing[]>>(key, {
        ...cached,
        pages: cached.pages.map((page, index) =>
          index === 0 ? [toHit(listing, location), ...page] : page,
        ),
      })
    }

    const stopListening = subscribeListings(addToList)
    return stopListening // when the search changes or the page closes
  }, [queryClient, search, filters, location, user?.id])
  const hasSale = filters.kinds.includes('sale')
  const hasWanted = filters.kinds.includes('wanted')
  const showPrice = filters.kinds.length === 0 || hasSale || hasWanted
  const wantedOnly = hasWanted && !hasSale
  const browseQuery = params.toString()
  const setFilter = <K extends keyof FilterState>(
    key: K,
    value: FilterState[K],
  ) => {
    const nextFilters = { ...filters, [key]: value }
    if (
      key === 'kinds' &&
      !(value as string[]).includes('sale') &&
      !(value as string[]).includes('wanted')
    ) {
      nextFilters.minPrice = ''
      nextFilters.maxPrice = ''
    }
    setParams((current) => {
      const next = new URLSearchParams(current)
      ;['type', 'category', 'minPrice', 'maxPrice', 'sort'].forEach((name) =>
        next.delete(name),
      )
      nextFilters.kinds.forEach((item) => next.append('type', item))
      nextFilters.categories.forEach((item) => next.append('category', item))
      if (nextFilters.minPrice) next.set('minPrice', nextFilters.minPrice)
      if (nextFilters.maxPrice) next.set('maxPrice', nextFilters.maxPrice)
      if (nextFilters.sort !== 'relevance') next.set('sort', nextFilters.sort)
      return next
    })
  }

  return (
    <Box>
      <Typography variant="h4" component="h1" gutterBottom>
        Browse listings
      </Typography>
      {locationMessage && (
        <Alert severity="info" sx={{ mb: 2 }}>
          {locationMessage}
        </Alert>
      )}
      <Stack
        direction={{ xs: 'column', md: 'row' }}
        spacing={3}
        sx={{ alignItems: 'flex-start' }}
      >
        <Paper
          component="section"
          id="filter-section"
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
            <Box>
              <Typography variant="body2" color="text.secondary" sx={{ mb: 1 }}>
                Listing type
              </Typography>
              <ToggleButtonGroup
                value={filters.kinds}
                onChange={(_, values: string[]) => setFilter('kinds', values)}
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
            </Box>
            {showPrice && (
              <Stack direction="row" spacing={1}>
                {!wantedOnly && (
                  <TextField
                    fullWidth
                    label="Minimum price"
                    type="text"
                    value={filters.minPrice}
                    onChange={(event) => {
                      if (/^\d*$/.test(event.target.value))
                        setFilter('minPrice', event.target.value)
                    }}
                    onKeyDown={(event) => {
                      if (
                        event.key.length === 1 &&
                        !/\d/.test(event.key) &&
                        !event.ctrlKey &&
                        !event.metaKey
                      )
                        event.preventDefault()
                    }}
                    onBeforeInput={(event) => {
                      const data = (event.nativeEvent as InputEvent).data
                      if (data && /\D/.test(data)) event.preventDefault()
                    }}
                    slotProps={{
                      htmlInput: { inputMode: 'numeric', pattern: '[0-9]*' },
                    }}
                  />
                )}
                <TextField
                  fullWidth
                  label={wantedOnly ? 'Maximum wanted price' : 'Maximum price'}
                  type="text"
                  value={filters.maxPrice}
                  onChange={(event) => {
                    if (/^\d*$/.test(event.target.value))
                      setFilter('maxPrice', event.target.value)
                  }}
                  onKeyDown={(event) => {
                    if (
                      event.key.length === 1 &&
                      !/\d/.test(event.key) &&
                      !event.ctrlKey &&
                      !event.metaKey
                    )
                      event.preventDefault()
                  }}
                  onBeforeInput={(event) => {
                    const data = (event.nativeEvent as InputEvent).data
                    if (data && /\D/.test(data)) event.preventDefault()
                  }}
                  slotProps={{
                    htmlInput: { inputMode: 'numeric', pattern: '[0-9]*' },
                  }}
                />
              </Stack>
            )}
            <FormControl fullWidth>
              <InputLabel id="listing-sort-label">Sort by</InputLabel>
              <Select
                labelId="listing-sort-label"
                value={filters.sort}
                label="Sort by"
                onChange={(event) =>
                  setFilter('sort', event.target.value as FilterState['sort'])
                }
              >
                <MenuItem value="relevance">Relevance</MenuItem>
                <MenuItem value="newest">Newest</MenuItem>
                <MenuItem value="distance">Distance</MenuItem>
                <MenuItem value="price_asc">Price: low to high</MenuItem>
                <MenuItem value="price_desc">Price: high to low</MenuItem>
              </Select>
            </FormControl>
            <CategoryTree
              categories={categories}
              selectedItems={filters.categories}
              onChange={(items) => setFilter('categories', items)}
            />
          </Stack>
        </Paper>
        <Box
          component="section"
          id="items-section"
          sx={{ flex: 1, width: '100%' }}
        >
          {isPending && (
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
              {Array.from({ length: 8 }, (_, index) => (
                <Skeleton
                  key={index}
                  variant="rounded"
                  animation="wave"
                  height={280}
                />
              ))}
            </Box>
          )}
          {error && <Alert severity="error">Could not load listings.</Alert>}
          {data && data.length === 0 && (
            <Typography>No listings found.</Typography>
          )}
          {data && (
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
              {data.map((listing) => (
                <ListingCard
                  key={listing.id}
                  {...listing}
                  query={browseQuery}
                />
              ))}
            </Box>
          )}
          <Box ref={loadMoreRef} sx={{ height: 1 }} aria-hidden="true" />
          {hasNextPage && (
            <Button
              onClick={loadMore}
              disabled={isFetchingNextPage}
              sx={{ display: 'block', mx: 'auto', mt: 2 }}
            >
              Load more listings
            </Button>
          )}
        </Box>
      </Stack>
      {user && (
        <SpeedDial
          ariaLabel="Create a listing"
          icon={
            <SpeedDialIcon
              sx={{
                display: 'flex',
                alignItems: 'center',
                justifyContent: 'center',
              }}
            />
          }
          onClick={() => setCreateOpen(true)}
          sx={{ position: 'fixed', right: 24, bottom: 24 }}
        />
      )}
      <CreateListingPage
        user={user}
        open={createOpen}
        onClose={() => setCreateOpen(false)}
      />
    </Box>
  )
}
