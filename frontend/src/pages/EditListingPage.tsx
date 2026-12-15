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
  Checkbox,
  FormControl,
  FormControlLabel,
  FormGroup,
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
import { editListing, getListing, uploadImages } from '../api/listings'
import CategoryTree from '../components/CategoryTree'
import AnimatedDrawer from '../components/AnimatedDrawer'
import GoogleLocationPicker from '../components/GoogleLocationPicker'
import type { MapLocation } from '../components/GoogleLocationPicker'
import { validateImageFile } from '../utils/imageValidation'
import { validateListingFields } from '../utils/listingValidation'
import TagInput from '../components/TagInput'
import { useCategories } from '../hooks/useMarketplaceQueries'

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
    condition: '',
    tags: [] as string[],
    quantity: '1',
    negotiable: false,
    delivery: ['pickup'] as string[],
    status: 'active',
  })
  const [location, setLocation] = useState<MapLocation>({
    lng: 10.39,
    lat: 55.4,
  })
  const [file, setFile] = useState<File | null>(null)
  const [selectedCategories, setSelectedCategories] = useState(['home'])
  const [preview, setPreview] = useState<string | null>(null)
  const [error, setError] = useState('')
  const [isDragging, setIsDragging] = useState(false)
  const [saving, setSaving] = useState(false)
  const [locationChanged, setLocationChanged] = useState(false)
  const [imageChanged, setImageChanged] = useState(false)
  const [fieldErrors, setFieldErrors] = useState<{
    title?: string
    price?: string
    quantity?: string
    category?: string
    location?: string
    delivery?: string
    file?: string
  }>({})

  const { data: categories } = useCategories()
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
      condition: listing.condition ?? '',
      tags: listing.tags,
      quantity: String(listing.quantity),
      negotiable: listing.negotiable,
      delivery: listing.delivery,
      status: listing.status,
    })
    setSelectedCategories([listing.category])
    setLocation({
      lng: listing.lon ?? 10.39,
      lat: listing.lat ?? 55.4,
    })
    setPreview(listing.imageUrls[0] ? `/images/${listing.imageUrls[0]}` : null)
    setFile(null)
    setLocationChanged(false)
    setImageChanged(false)
    setError('')
    setFieldErrors({})
  }, [listing])

  useEffect(
    () => () => {
      if (preview?.startsWith('blob:')) URL.revokeObjectURL(preview)
    },
    [preview],
  )

  const updateLocation = useCallback((next: MapLocation, address?: string) => {
    setLocation(next)
    setLocationChanged(true)
    if (address)
      setForm((old) => ({ ...old, city: address.split(',')[0].trim() }))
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
    setFieldErrors((old) => ({ ...old, file: undefined }))
    if (incoming.length !== 1) {
      setFieldErrors((old) => ({
        ...old,
        file: 'Listings support one image. Choose or drop a single JPEG or PNG.',
      }))
      return
    }
    const errors = await Promise.all(incoming.map(validateImageFile))
    const invalid = errors.find(Boolean)
    if (invalid) {
      setFieldErrors((old) => ({ ...old, file: invalid }))
      return
    }
    setFile(incoming[0])
    setImageChanged(true)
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
    const nextErrors: typeof fieldErrors = validateListingFields(form, 3)
    const quantity = Number(form.quantity)
    if (!form.category.trim()) nextErrors.category = 'Choose a category.'
    if (!Number.isFinite(location.lat) || !Number.isFinite(location.lng)) {
      nextErrors.location = 'Choose a valid location on the map.'
    }
    setFieldErrors(nextErrors)
    if (Object.keys(nextErrors).length > 0) return
    setSaving(true)
    try {
      const imageUrls = file
        ? await uploadImages('listings', [file])
        : undefined
      await editListing({
        listingId: listing.id,
        sellerId: listing.sellerId,
        expectedVersion: listing.version,
        reason: `User edit`,
        title:
          form.title.trim() !== listing.title ? form.title.trim() : undefined,
        description:
          form.description !== listing.description
            ? form.description
            : undefined,
        price: form.price || undefined,
        clearPrice: !form.price && Boolean(listing.price),
        kind: form.kind !== listing.kind ? form.kind : undefined,
        category:
          form.category !== listing.category ? form.category : undefined,
        tags: form.tags,
        imageUrls: imageChanged ? (imageUrls ?? []) : undefined,
        lon: locationChanged ? location.lng : undefined,
        lat: locationChanged ? location.lat : undefined,
        quantity,
        negotiable: form.negotiable,
        condition: form.condition || undefined,
        clearCondition: !form.condition && Boolean(listing.condition),
        delivery: form.delivery,
        status: form.status,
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
          <Alert severity="error">You can only edit your own listings.</Alert>
        ) : (
          <Stack component="form" onSubmit={handleSubmit} spacing={3}>
            <Card>
              <CardContent>
                <Stack spacing={2.5}>
                  <Typography variant="h6">What are you selling?</Typography>
                  <FormControl fullWidth>
                    <InputLabel>Status</InputLabel>
                    <Select
                      label="Status"
                      value={form.status}
                      onChange={(e) =>
                        setForm({ ...form, status: e.target.value })
                      }
                    >
                      <MenuItem value="active">Active</MenuItem>
                      <MenuItem value="reserved">Reserved</MenuItem>
                      <MenuItem value="sold">Sold</MenuItem>
                      <MenuItem value="expired">Expired</MenuItem>
                    </Select>
                  </FormControl>
                  <TextField
                    label="Title"
                    value={form.title}
                    error={Boolean(fieldErrors.title)}
                    helperText={fieldErrors.title}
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
                  <Stack spacing={0.5}>
                    <FormControlLabel
                      sx={{ m: 0 }}
                      control={
                        <Checkbox
                          checked={form.negotiable}
                          onChange={(e) =>
                            setForm({ ...form, negotiable: e.target.checked })
                          }
                        />
                      }
                      label="Price is negotiable"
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
                          error={Boolean(fieldErrors.price)}
                          helperText={fieldErrors.price}
                          onChange={(e) => {
                            const value = e.target.value
                            if (/^\d*(?:\.\d{0,2})?$/.test(value))
                              setForm({ ...form, price: value })
                          }}
                          onKeyDown={(event) => {
                            if (
                              event.key.length === 1 &&
                              !/[\d.]/.test(event.key) &&
                              !event.ctrlKey &&
                              !event.metaKey
                            )
                              event.preventDefault()
                          }}
                          onBeforeInput={(event) => {
                            const data = (event.nativeEvent as InputEvent).data
                            if (data && /[^\d.]/.test(data))
                              event.preventDefault()
                          }}
                          slotProps={{
                            htmlInput: {
                              inputMode: 'numeric',
                              pattern: '[0-9]*',
                            },
                          }}
                          fullWidth
                        />
                      )}
                    </Stack>
                  </Stack>
                  <Stack direction={{ xs: 'column', sm: 'row' }} spacing={2}>
                    <FormControl fullWidth>
                      <InputLabel>Condition</InputLabel>
                      <Select
                        label="Condition"
                        value={form.condition}
                        onChange={(e) =>
                          setForm({ ...form, condition: e.target.value })
                        }
                      >
                        <MenuItem value="new">New</MenuItem>
                        <MenuItem value="like_new">Like new</MenuItem>
                        <MenuItem value="good">Good</MenuItem>
                        <MenuItem value="fair">Fair</MenuItem>
                        <MenuItem value="poor">Poor</MenuItem>
                      </Select>
                    </FormControl>
                    <TextField
                      label="Quantity"
                      type="number"
                      value={form.quantity}
                      sx={{
                        '& input[type=number]': {
                          MozAppearance: 'textfield',
                          '&::-webkit-outer-spin-button, &::-webkit-inner-spin-button':
                            {
                              WebkitAppearance: 'none',
                              margin: 0,
                            },
                        },
                      }}
                      error={Boolean(fieldErrors.quantity)}
                      helperText={fieldErrors.quantity}
                      onChange={(e) =>
                        setForm({ ...form, quantity: e.target.value })
                      }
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
                      slotProps={{ htmlInput: { min: 1, step: 1 } }}
                      fullWidth
                    />
                  </Stack>
                  <Box>
                    <Typography variant="body2" color="text.secondary">
                      Delivery options
                    </Typography>
                    <FormGroup row>
                      {[
                        ['pickup', 'Pickup'],
                        ['local_delivery', 'Local delivery'],
                        ['shipping', 'Shipping'],
                      ].map(([value, label]) => (
                        <FormControlLabel
                          key={value}
                          control={
                            <Checkbox
                              checked={form.delivery.includes(value)}
                              onChange={(e) =>
                                setForm({
                                  ...form,
                                  delivery: e.target.checked
                                    ? [...form.delivery, value]
                                    : form.delivery.filter(
                                        (item) => item !== value,
                                      ),
                                })
                              }
                            />
                          }
                          label={label}
                        />
                      ))}
                    </FormGroup>
                    {fieldErrors.delivery && (
                      <Typography variant="body2" color="error">
                        {fieldErrors.delivery}
                      </Typography>
                    )}
                  </Box>
                  <Box>
                    <TagInput
                      value={form.tags}
                      onChange={(tags) => setForm({ ...form, tags })}
                    />
                  </Box>
                  <Box>
                    <CategoryTree
                      categories={categories}
                      selectedItems={selectedCategories}
                      onChange={(items) => {
                        setSelectedCategories(items)
                        const category = items.at(-1)
                        if (category) setForm((old) => ({ ...old, category }))
                      }}
                    />
                    {fieldErrors.category && (
                      <Typography variant="body2" color="error">
                        {fieldErrors.category}
                      </Typography>
                    )}
                  </Box>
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
                      borderColor: fieldErrors.file
                        ? 'error.main'
                        : isDragging
                          ? 'primary.main'
                          : 'divider',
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
                    {fieldErrors.file && (
                      <Typography variant="body2" color="error">
                        {fieldErrors.file}
                      </Typography>
                    )}
                    <Button component="label" variant="outlined" sx={{ mt: 2 }}>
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
                          setImageChanged(true)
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
                    error={Boolean(fieldErrors.location)}
                    helperText={fieldErrors.location}
                  />
                </Stack>
              </CardContent>
            </Card>
            {error && <Alert severity="error">{error}</Alert>}
            <Button
              type="submit"
              variant="contained"
              size="large"
              disabled={saving}
            >
              {saving ? 'Saving...' : 'Save changes'}
            </Button>
          </Stack>
        )}
      </Box>
    </AnimatedDrawer>
  )
}
