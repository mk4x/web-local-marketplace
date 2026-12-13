import { useCallback, useEffect, useState } from 'react'
import type { SubmitEvent } from 'react'
import { Link } from 'react-router'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  FormControl,
  IconButton,
  InputLabel,
  MenuItem,
  Select,
  Skeleton,
  Stack,
  TextField,
  Typography,
} from '@mui/material'
import CloseIcon from '@mui/icons-material/Close'
import type { CurrentUser } from '../api/auth'
import {
  editListing,
  getCategories,
  getListing,
  uploadImages,
} from '../api/listings'
import CategoryTree from '../components/CategoryTree'
import AnimatedDrawer from '../components/AnimatedDrawer'
import GoogleLocationPicker from '../components/GoogleLocationPicker'
import type { MapLocation } from '../components/GoogleLocationPicker'
import { validateImageFile } from '../utils/imageValidation'

export default function EditListingPage({
  user,
  open,
  onClose,
  listingId,
}: {
  user: CurrentUser | null
  open: boolean
  onClose: () => void
  listingId: string | null
}) {
  const qc = useQueryClient()
  const [form, setForm] = useState({
    title: '',
    description: '',
    category: 'home',
    kind: 'sale',
    price: '',
  })
  const [location, setLocation] = useState<MapLocation>({
    lng: 10.39,
    lat: 55.4,
  })
  const [file, setFile] = useState<File | null>(null)
  const [selectedCategories, setSelectedCategories] = useState(['home'])
  const [preview, setPreview] = useState<string | null>(null)
  const [reason, setReason] = useState('')
  const [error, setError] = useState('')
  const [isDragging, setIsDragging] = useState(false)
  const [saving, setSaving] = useState(false)

  const { data: categories } = useQuery({
    queryKey: ['categories'],
    queryFn: getCategories,
  })
  const { data: listing, isPending } = useQuery({
    queryKey: ['listing', listingId],
    queryFn: () => getListing(listingId!),
    enabled: !!listingId && open,
  })

  // seed form, location and photo from the loaded listing
  useEffect(() => {
    if (!listing) return
    setForm({
      title: listing.title,
      description: listing.description,
      category: listing.category,
      kind: listing.kind,
      price: listing.price ?? '',
    })
    setSelectedCategories([listing.category])
    setLocation({
      lng: listing.lon ?? 10.39,
      lat: listing.lat ?? 55.4,
    })
    setPreview(
      listing.imageUrls[0] ? `/images/${listing.imageUrls[0]}` : null,
    )
    setFile(null)
    setReason('')
    setError('')
  }, [listing])

  useEffect(
    () => () => {
      if (preview?.startsWith('blob:')) URL.revokeObjectURL(preview)
    },
    [preview],
  )

  const updateLocation = useCallback((next: MapLocation, address?: string) => {
    setLocation(next)
    if (address) setForm((old) => ({ ...old, city: address.split(',')[0].trim() }))
  }, [])

  if (!user)
    return (
      <AnimatedDrawer open={open} onClose={onClose}>
        <Box>
          <Typography>
            Please <Link to="/login">log in or register</Link> to edit a
            listing.
          </Typography>
        </Box>
      </AnimatedDrawer>
    )

  async function chooseFiles(incoming: File[]) {
    setError('')
    if (incoming.length !== 1) {
      setError(
        'Listings support one image. Choose or drop a single JPEG or PNG.',
      )
      return
    }
    const errors = await Promise.all(incoming.map(validateImageFile))
    const invalid = errors.find(Boolean)
    if (invalid) {
      setError(invalid)
      return
    }
    setFile(incoming[0])
    setPreview(URL.createObjectURL(incoming[0]))
  }

  function handleSubmit(event: SubmitEvent<HTMLFormElement>) {
    if (!event.nativeEvent.submitter) {
      event.preventDefault()
      return
    }
    void submit(event)
  }

  async function submit(event: SubmitEvent<HTMLFormElement>) {
    if (!user || !listing) return
    const activeElement = document.activeElement
    if (
      activeElement?.tagName.toLowerCase() === 'gmp-place-autocomplete' ||
      activeElement?.closest('.google-place-autocomplete')
    ) {
      event.preventDefault()
      return
    }
    event.preventDefault()
    setError('')
    if (form.title.trim().length < 3) {
      setError('Title must be at least 3 characters.')
      return
    }
    if (
      form.price &&
      (!Number.isFinite(Number(form.price)) || Number(form.price) < 0)
    ) {
      setError('Price must be a positive number or zero.')
      return
    }
    if (!reason.trim()) {
      setError('A reason for the change is required.')
      return
    }
    setSaving(true)
    try {
      const imageUrls = file ? await uploadImages('listings', [file]) : undefined
      await editListing({
        listingId: listing.id,
        sellerId: listing.sellerId,
        expectedVersion: listing.version,
        reason,
        title: form.title !== listing.title ? form.title : undefined,
        description:
          form.description !== listing.description
            ? form.description
            : undefined,
        price:
          form.price !== (listing.price ?? '')
            ? form.price || undefined
            : undefined,
        kind: form.kind !== listing.kind ? form.kind : undefined,
        category:
          form.category !== listing.category ? form.category : undefined,
        imageUrls,
        lon: location.lng !== listing.lon ? location.lng : undefined,
        lat: location.lat !== listing.lat ? location.lat : undefined,
      })
      qc.invalidateQueries({ queryKey: ['listing', listing.id] })
      qc.invalidateQueries({ queryKey: ['my-listings'] })
      onClose()
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Could not save changes.')
    } finally {
      setSaving(false)
    }
  }

  return (
    <AnimatedDrawer open={open} onClose={onClose}>
      <Box>
        {isPending ? (
          <Skeleton variant="rounded" animation="wave" height={400} />
        ) : !listing ? (
          <Typography>Listing not found.</Typography>
        ) : listing.sellerId !== user.id ? (
          <Alert severity="error">
            You can only edit your own listings.
          </Alert>
        ) : (
          <Stack component="form" onSubmit={handleSubmit} spacing={3}>
            <Card>
              <CardContent>
                <Stack spacing={2.5}>
                  <Typography variant="h6">What are you selling?</Typography>
                  <TextField
                    label="Title"
                    value={form.title}
                    onChange={(e) =>
                      setForm({ ...form, title: e.target.value })
                    }
                    required
                    fullWidth
                  />
                  <TextField
                    label="Description"
                    value={form.description}
                    onChange={(e) =>
                      setForm({ ...form, description: e.target.value })
                    }
                    multiline
                    minRows={5}
                    fullWidth
                  />
                  <Stack direction={{ xs: 'column', sm: 'row' }} spacing={2}>
                    <FormControl fullWidth>
                      <InputLabel>Type</InputLabel>
                      <Select
                        label="Type"
                        value={form.kind}
                        onChange={(e) => {
                          const kind = e.target.value
                          setForm({
                            ...form,
                            kind,
                            price:
                              kind === 'free' || kind === 'trade'
                                ? ''
                                : form.price,
                          })
                        }}
                      >
                        <MenuItem value="sale">For sale</MenuItem>
                        <MenuItem value="wanted">Wanted</MenuItem>
                        <MenuItem value="trade">Trade</MenuItem>
                        <MenuItem value="free">Free</MenuItem>
                      </Select>
                    </FormControl>
                    {form.kind !== 'free' && form.kind !== 'trade' && (
                      <TextField
                        label={
                          form.kind === 'wanted' ? 'Maximum price' : 'Price'
                        }
                        type="text"
                        value={form.price}
                        onChange={(e) => {
                          const value = e.target.value
                          if (/^\d*$/.test(value))
                            setForm({ ...form, price: value })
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
                        fullWidth
                      />
                    )}
                  </Stack>
                  <CategoryTree
                    categories={categories}
                    selectedItems={selectedCategories}
                    onChange={(items) => {
                      setSelectedCategories(items)
                      const category = items.at(-1)
                      if (category)
                        setForm((old) => ({ ...old, category }))
                    }}
                  />
                </Stack>
              </CardContent>
            </Card>
            <Card>
              <CardContent>
                <Stack spacing={2.5}>
                  <Typography variant="h6">Photo</Typography>
                  <Box
                    onDragOver={(e) => {
                      e.preventDefault()
                      setIsDragging(true)
                    }}
                    onDragLeave={() => setIsDragging(false)}
                    onDrop={(e) => {
                      e.preventDefault()
                      setIsDragging(false)
                      void chooseFiles(Array.from(e.dataTransfer.files))
                    }}
                    sx={{
                      border: '2px dashed',
                      borderColor: isDragging ? 'primary.main' : 'divider',
                      borderRadius: 2,
                      p: 4,
                      textAlign: 'center',
                      bgcolor: isDragging
                        ? 'action.hover'
                        : 'background.default',
                    }}
                  >
                    <Typography>Drag and drop photo here</Typography>
                    <Typography variant="body2" color="text.secondary">
                      JPEG or PNG - Up to 12 MB and 4096 x 4096 pixels
                    </Typography>
                    <Button
                      component="label"
                      variant="outlined"
                      sx={{ mt: 2 }}
                    >
                      Choose photo
                      <input
                        hidden
                        type="file"
                        accept="image/jpeg,image/png"
                        onChange={(e) =>
                          void chooseFiles(Array.from(e.target.files ?? []))
                        }
                      />
                    </Button>
                  </Box>
                  {preview && (
                    <Box
                      sx={{
                        position: 'relative',
                        display: 'inline-flex',
                        alignSelf: 'center',
                      }}
                    >
                      <Box
                        component="img"
                        src={preview}
                        alt="Listing preview"
                        sx={{
                          width: '100%',
                          maxHeight: 320,
                          objectFit: 'contain',
                          borderRadius: 1,
                        }}
                      />
                      <IconButton
                        aria-label="Remove listing picture"
                        onClick={() => {
                          setFile(null)
                          setPreview(null)
                        }}
                        size="small"
                        sx={{
                          position: 'absolute',
                          top: 4,
                          right: 4,
                          color: 'error.main',
                          bgcolor: 'background.paper',
                          '&:hover': { bgcolor: 'error.50' },
                        }}
                      >
                        <CloseIcon fontSize="small" />
                      </IconButton>
                    </Box>
                  )}
                </Stack>
              </CardContent>
            </Card>
            <Card>
              <CardContent>
                <Stack spacing={2.5}>
                  <Typography variant="h6">Where is it?</Typography>
                  <GoogleLocationPicker
                    value={location}
                    onChange={updateLocation}
                  />
                </Stack>
              </CardContent>
            </Card>
            <Card>
              <CardContent>
                <Stack spacing={2}>
                  <Typography variant="h6">Change reason</Typography>
                  <TextField
                    label="Reason for change"
                    value={reason}
                    onChange={(e) => setReason(e.target.value)}
                    required
                    fullWidth
                  />
                </Stack>
              </CardContent>
            </Card>
            {error && <Alert severity="error">{error}</Alert>}
            <Button
              type="submit"
              variant="contained"
              size="large"
              disabled={saving || !reason.trim()}
            >
              {saving ? 'Saving...' : 'Save changes'}
            </Button>
          </Stack>
        )}
      </Box>
    </AnimatedDrawer>
  )
}