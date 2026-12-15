import { request } from 'graphql-request'
import { socket } from './chat'

// gql-request needs a full url, a relative one throws
const url = window.location.origin + '/graphql'

export async function getListing(id: string) {
  const data = await request<{ listing: ListingDetail | null }>(
    url,
    `query ($id: ID!) {
      listing(id: $id) {
      id sellerId sellerName version title description
      category kind status price imageUrls lon lat
      tags condition currency negotiable quantity delivery
      seller { id displayName avatarUrl bio }
    }
  }`,
    { id },
  )
  return data.listing
}

export async function getCategories() {
  const data = await request<{
    categories: { path: string; label: string }[]
  }>(url, `{ categories { path label } }`)
  return data.categories
}

export type Listing = {
  id: string
  title: string
  kind: string
  price: string | null
  distanceM: number
  thumbnail: string | null
}

// used when going into a listing
export type ListingDetail = {
  id: string
  sellerId: string
  sellerName: string
  version: number
  title: string
  description: string
  category: string
  tags: string[]
  kind: string
  status: string
  price: string | null
  imageUrls: string[]
  lon: number | null
  lat: number | null
  condition: string | null
  currency: string | null
  negotiable: boolean
  quantity: number
  delivery: string[]
  seller: {
    id: string
    displayName: string
    avatarUrl: string | null
    bio: string | null
  } | null
}

export type ListingEdit = {
  listingId: string
  sellerId: string
  expectedVersion: number
  reason: string
  title?: string
  description?: string
  price?: string
  kind?: string
  category?: string
  tags?: string[]
  imageUrls?: string[]
  lon?: number
  lat?: number
  quantity?: number
  negotiable?: boolean
  condition?: string
  delivery?: string[]
  status?: string
  clearPrice?: boolean
  clearCondition?: boolean
}

export type NewListing = {
  title: string
  description: string
  category: string
  kind: string
  price: string
  tags: string[]
  condition: string | null
  negotiable: boolean
  quantity: number
  delivery: string[]
  imageUrls?: string[]
  lon: number
  lat: number
  city: string
}

export type Filters = {
  kinds: string[]
  categories: string[]
  minPrice: string
  maxPrice: string
  sort: 'relevance' | 'newest' | 'distance' | 'price_asc' | 'price_desc'
}

export const SEARCH_PAGE = 50

export async function searchListings(
  text: string,
  filters: Filters,
  location = { lon: 10.39, lat: 55.4 },
  offset = 0,
  limit = SEARCH_PAGE,
  personalized = false,
) {
  const data = await request<{ searchListings: Listing[] }>(
    url,
    `query ($filter: SearchFilterInput!, $personalized: Boolean!) {
      searchListings(filter: $filter, personalized: $personalized) {
        id title kind price distanceM thumbnail
      }
    }`,
    {
      filter: {
        lon: location.lon,
        lat: location.lat,
        text: text || null,
        limit,
        offset,
        kinds: filters.kinds.length ? filters.kinds : null,
        categories: filters.categories.length ? filters.categories : null,
        minPrice: filters.minPrice || null,
        maxPrice: filters.maxPrice || null,
        sort: filters.sort,
      },
      personalized,
    },
  )
  return data.searchListings
}

export async function getMyListings(limit = 50, offset = 0) {
  const data = await request<{ myListings: ListingDetail[] }>(
    url,
    `query ($limit: Int!, $offset: Int!) {
      myListings(limit: $limit, offset: $offset) {
        id sellerId sellerName version title description
        category kind status price imageUrls lon lat
        tags condition currency negotiable quantity delivery
      }
    }`,
    { limit, offset },
  )
  return data.myListings
}

export type ListingInteraction = {
  type: 'view' | 'impression' | 'search'
  listingId?: string
  text?: string
  category?: string
  kind?: string
  minPrice?: string
  maxPrice?: string
}

export async function recordListingInteraction(
  interaction: ListingInteraction,
) {
  await request(
    url,
    `mutation ($input: ListingInteractionInput!) {
      recordListingInteraction(input: $input)
    }`,
    { input: interaction },
  )
}

export async function createListing(input: NewListing, sellerId: string) {
  const data = await request<{ createListing: { id: string } }>(
    url,
    `mutation ($input: NewListingInput!) {
      createListing(input: $input) { id }
    }`,
    {
      input: {
        ...input,
        imageUrls: input.imageUrls ?? [],
        price: input.price || null,
        sellerId,
        city: input.city,
        lon: input.lon,
        lat: input.lat,
      },
    },
  )
  return data.createListing.id
}

export async function uploadImages(
  folder: string,
  files: File[],
): Promise<string[]> {
  const body = new FormData()
  files.forEach((file) => body.append('file', file))

  const response = await fetch(`/images/${folder}`, {
    method: 'POST',
    body,
  })

  const data = await response.json()
  if (!response.ok) {
    throw new Error(data.error ?? `Upload failed (${response.status})`)
  }
  return data.paths as string[]
}

export async function editListing(input: ListingEdit) {
  const data = await request<{ editListing: ListingDetail | null }>(
    url,
    `mutation ($input: ListingEditInput!) {
      editListing(input: $input) {
        id sellerId sellerName version title description
        category kind status price imageUrls lon lat
        tags condition currency negotiable quantity delivery
      }
    }`,
    { input },
  )
  return data.editListing
}

// what the socket sends when someone creates a listing
export type NewListingEvent = {
  id: string
  title: string
  description: string
  category: string
  kind: string
  price: string | null
  imageUrls: string[]
  lon: number | null
  lat: number | null
}

// calls onNew with the listing every time someone creates one
export function subscribeListings(onNew: (l: NewListingEvent) => void) {
  return socket.subscribe<{ listingAdded: NewListingEvent }>(
    {
      query: `subscription { listingAdded {
        id title description category kind price imageUrls lon lat
      } }`,
    },
    {
      next: (r) => r.data && onNew(r.data.listingAdded),
      error: console.error,
      complete: () => {},
    },
  )
}

// does the new listing fit the search the user is looking at?
// same filters as the backend search, but the text check is simpler:
// every word just has to be in the title or description
export function matchesSearch(
  l: NewListingEvent,
  text: string,
  filters: Filters,
) {
  const words = text.toLowerCase().split(' ')
  const where = (l.title + ' ' + l.description).toLowerCase()
  if (!words.every((w) => where.includes(w))) return false

  if (filters.kinds.length > 0 && !filters.kinds.includes(l.kind)) {
    return false
  }
  if (
    filters.categories.length > 0 &&
    !filters.categories.some((c) => l.category.startsWith(c))
  ) {
    return false
  }

  const price = Number(l.price)
  if (filters.minPrice && (!l.price || price < Number(filters.minPrice))) {
    return false
  }
  if (filters.maxPrice && (!l.price || price > Number(filters.maxPrice))) {
    return false
  }
  return true
}

// same shape as a search result, so ListingCard can show it
export function toHit(
  l: NewListingEvent,
  me: { lon: number; lat: number },
): Listing {
  // rough distance, fine for "x km away": a degree is about 111 km, and in
  // denmark a degree east-west is only about 0.57 of that
  const dLat = ((l.lat ?? me.lat) - me.lat) * 111000
  const dLon = ((l.lon ?? me.lon) - me.lon) * 111000 * 0.57
  return {
    id: l.id,
    title: l.title,
    kind: l.kind,
    price: l.price,
    distanceM: Math.sqrt(dLat * dLat + dLon * dLon),
    thumbnail: l.imageUrls[0] ?? null,
  }
}
