import { useEffect, useState } from 'react'
import {
  APIProvider,
  AdvancedMarker,
  Map,
  useMap,
  useMapsLibrary,
} from '@vis.gl/react-google-maps'
import {
  Alert,
  Box,
  List,
  ListItemButton,
  ListItemText,
  Paper,
  Stack,
  TextField,
} from '@mui/material'

export type MapLocation = { lat: number; lng: number }

function PlaceAutocomplete({
  onChange,
  error,
  helperText,
}: {
  onChange: (location: MapLocation, address?: string) => void
  error?: boolean
  helperText?: string
}) {
  const places = useMapsLibrary('places')
  const [query, setQuery] = useState('')
  const [suggestions, setSuggestions] = useState<
    google.maps.places.AutocompleteSuggestion[]
  >([])
  const [searchError, setSearchError] = useState('')

  useEffect(() => {
    if (!places || query.trim().length < 2) {
      setSuggestions([])
      setSearchError('')
      return
    }
    let cancelled = false
    const timer = window.setTimeout(async () => {
      try {
        const response =
          await places.AutocompleteSuggestion.fetchAutocompleteSuggestions({
            input: query.trim(),
          })
        if (!cancelled) {
          setSuggestions(response.suggestions)
          setSearchError('')
        }
      } catch {
        if (!cancelled) {
          setSuggestions([])
          setSearchError(
            'Google Places could not search this location. Check that ' +
              'Places API (New) is enabled for GOOGLE_API_KEY.',
          )
        }
      }
    }, 250)
    return () => {
      cancelled = true
      window.clearTimeout(timer)
    }
  }, [places, query])

  async function selectSuggestion(
    suggestion: google.maps.places.AutocompleteSuggestion,
  ) {
    const prediction = suggestion.placePrediction
    if (!prediction) return
    const place = prediction.toPlace()
    await place.fetchFields({
      fields: ['location', 'viewport', 'formattedAddress'],
    })
    if (place.location) {
      onChange(
        { lat: place.location.lat(), lng: place.location.lng() },
        place.formattedAddress ?? undefined,
      )
    }
    setQuery(place.formattedAddress ?? '')
    setSuggestions([])
  }

  return (
    <Box sx={{ position: 'relative' }}>
      <TextField
        fullWidth
        label="Search for an address or place"
        error={error}
        helperText={helperText}
        value={query}
        onChange={(event) => setQuery(event.target.value)}
        onKeyDown={(event) => {
          if (event.key === 'Enter') event.preventDefault()
        }}
        onBlur={() => window.setTimeout(() => setSuggestions([]), 150)}
        autoComplete="off"
      />
      {searchError && (
        <Alert severity="error" sx={{ mt: 1 }}>
          {searchError}
        </Alert>
      )}
      {suggestions.length > 0 && (
        <Paper
          sx={{ position: 'absolute', zIndex: 2, left: 0, right: 0, mt: 0.5 }}
        >
          <List disablePadding>
            {suggestions.map((suggestion, index) => (
              <ListItemButton
                key={suggestion.placePrediction?.placeId ?? index}
                onMouseDown={(event) => event.preventDefault()}
                onClick={() => void selectSuggestion(suggestion)}
              >
                <ListItemText
                  primary={suggestion.placePrediction?.text.toString()}
                />
              </ListItemButton>
            ))}
          </List>
        </Paper>
      )}
    </Box>
  )
}

function InteractiveMap({
  value,
  onChange,
}: {
  value: MapLocation
  onChange: (location: MapLocation, address?: string) => void
}) {
  const geocoding = useMapsLibrary('geocoding')
  return (
    <Map
      defaultCenter={value}
      defaultZoom={13}
      mapId="DEMO_MAP_ID"
      gestureHandling="greedy"
      disableDefaultUI
      className="h-[360px] w-full"
      onClick={(event) => {
        const point = event.detail.latLng
        if (!point) return
        const location = { lat: point.lat, lng: point.lng }
        if (!geocoding) {
          onChange(location)
          return
        }
        new geocoding.Geocoder().geocode({ location }, (results, status) =>
          onChange(
            location,
            status === 'OK' ? results?.[0]?.formatted_address : undefined,
          ),
        )
      }}
    >
      <MapCamera value={value} />
      <AdvancedMarker position={value} />
    </Map>
  )
}

function MapCamera({ value }: { value: MapLocation }) {
  const map = useMap()
  const { lat, lng } = value
  useEffect(() => {
    map?.panTo({ lat, lng })
  }, [map, lat, lng])
  return null
}

export default function GoogleLocationPicker({
  value,
  onChange,
  error,
  helperText,
}: {
  value: MapLocation
  onChange: (location: MapLocation, address?: string) => void
  error?: boolean
  helperText?: string
}) {
  const apiKey = import.meta.env.GOOGLE_API_KEY as string | undefined
  if (!apiKey)
    return <Alert severity="warning">Set GOOGLE_API_KEY before building.</Alert>
  return (
    <APIProvider apiKey={apiKey} libraries={['places']}>
      <Stack spacing={2}>
        <PlaceAutocomplete
          onChange={onChange}
          error={error}
          helperText={helperText}
        />
        <InteractiveMap value={value} onChange={onChange} />
      </Stack>
    </APIProvider>
  )
}

export function GoogleLocationMap({ value }: { value: MapLocation }) {
  const apiKey = import.meta.env.GOOGLE_API_KEY as string | undefined
  if (!apiKey)
    return <Alert severity="warning">Google Maps is not configured.</Alert>
  return (
    <APIProvider apiKey={apiKey}>
      <Map
        defaultCenter={value}
        defaultZoom={14}
        mapId="DEMO_MAP_ID"
        gestureHandling="greedy"
        disableDefaultUI
        className="h-[450px] w-full"
      >
        <AdvancedMarker position={value} />
      </Map>
    </APIProvider>
  )
}
