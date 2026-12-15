import { useCallback, useEffect, useRef, useState } from 'react'
import type { SubmitEvent } from 'react'
import { Link, useNavigate } from 'react-router'
import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  CircularProgress,
  Checkbox,
  FormControl,
  FormControlLabel,
  FormGroup,
  IconButton,
  InputLabel,
  MenuItem,
  Select,
  Stack,
  TextField,
  Typography,
} from '@mui/material'
import CloseIcon from '@mui/icons-material/Close'
import type { CurrentUser } from '../api/auth'
import { createListing, uploadImages } from '../api/listings'
import { useCategories } from '../hooks/useMarketplaceQueries'
import CategoryTree from '../components/CategoryTree'
import AnimatedDrawer from '../components/AnimatedDrawer'
import GoogleLocationPicker from '../components/GoogleLocationPicker'
import type { MapLocation } from '../components/GoogleLocationPicker'
import { validateImageFile } from '../utils/imageValidation'
import { validateListingFields } from '../utils/listingValidation'
import TagInput from '../components/TagInput'

type FieldErrors = {
  title?: string
  price?: string
  quantity?: string
  delivery?: string
  city?: string
  file?: string
}

export default function CreateListingPage({
  user,
  open,
  onClose,
}: {
  user: CurrentUser | null
  open: boolean
  onClose: () => void
}) {
  const [form, setForm] = useState({
    title: '',
    description: '',
    category: 'home',
    kind: 'sale',
    price: '',
    city: 'Odense',
    tags: [] as string[],
    condition: '',
    quantity: '1',
    negotiable: false,
    delivery: ['pickup'] as string[],
  })
  const [location, setLocation] = useState<MapLocation>({
    lng: 10.39,
    lat: 55.4,
  })
  const [file, setFile] = useState<File | null>(null)
  const [selectedCategories, setSelectedCategories] = useState(['home'])
  const [preview, setPreview] = useState<string | null>(null)
  const [fieldErrors, setFieldErrors] = useState<FieldErrors>({})
  const [publishState, setPublishState] = useState<'idle' | 'sent'>('idle')
  const [showPublishProgress, setShowPublishProgress] = useState(false)
  const publishCleanupRef = useRef<(() => void) | null>(null)
  const [isDragging, setIsDragging] = useState(false)
  const [locationMessage, setLocationMessage] = useState('')
  const navigate = useNavigate()
  const { data: categories } = useCategories()

  useEffect(() => {
    if (!navigator.geolocation) {
      setLocationMessage(
        'Location access is unavailable; choose your location on the map.',
      )
      return
    }
    navigator.geolocation.getCurrentPosition(
      (position) =>
        setLocation({
          lng: position.coords.longitude,
          lat: position.coords.latitude,
        }),
      () =>
        setLocationMessage(
          'We could not access your location; choose it on the map instead.',
        ),
      { timeout: 8000 },
    )
  }, [])
  useEffect(
    () => () => {
      if (preview) URL.revokeObjectURL(preview)
    },
    [preview],
  )
  useEffect(() => () => publishCleanupRef.current?.(), [])

  const updateLocation = useCallback((next: MapLocation, address?: string) => {
    setLocation(next)
    if (address) {
      setForm((old) => ({ ...old, city: address.split(',')[0].trim() }))
      setFieldErrors((old) => ({ ...old, city: undefined }))
    }
  }, [])

  if (!user)
    return (
      <AnimatedDrawer open={open} onClose={onClose}>
        <Box>
          <Typography>
            Please <Link to="/login">log in or register</Link> to sell an item.
          </Typography>
        </Box>
      </AnimatedDrawer>
    )

  async function chooseFiles(incoming: File[]) {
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
    if (!user) return
    const activeElement = document.activeElement
    if (
      activeElement?.tagName.toLowerCase() === 'gmp-place-autocomplete' ||
      activeElement?.closest('.google-place-autocomplete')
    ) {
      event.preventDefault()
      return
    }
    event.preventDefault()
    const nextErrors: FieldErrors = validateListingFields(form)
    const quantity = Number(form.quantity)
    if (!form.city.trim()) nextErrors.city = 'Choose a place on the map.'
    setFieldErrors(nextErrors)
    if (Object.keys(nextErrors).length > 0) {
      return
    }

    publishCleanupRef.current?.()
    const sellerId = user.id
    setPublishState('sent')
    setShowPublishProgress(false)
    let requestInFlight = false
    let delivered = false
    const progressTimer = window.setTimeout(
      () => setShowPublishProgress(true),
      2000,
    )

    async function attemptPublish() {
      if (requestInFlight || delivered) return
      requestInFlight = true
      try {
        const imageUrls = file ? await uploadImages('listings', [file]) : []
        const id = await createListing(
          {
            ...form,
            tags: form.tags,
            condition: form.condition || null,
            quantity,
            lon: location.lng,
            lat: location.lat,
            imageUrls,
          },
          sellerId,
        )
        delivered = true
        cleanup()
        setShowPublishProgress(false)
        setPublishState('idle')
        onClose()
        navigate(`/listings/${id}`)
      } catch {
        requestInFlight = false
        if (!navigator.onLine) return
        cleanup()
        setPublishState('idle')
      }
    }

    function cleanup() {
      window.clearTimeout(progressTimer)
      window.removeEventListener('online', attemptPublish)
      publishCleanupRef.current = null
    }

    window.addEventListener('online', attemptPublish)
    publishCleanupRef.current = cleanup
    void attemptPublish()
  }

  return (
    <AnimatedDrawer open={open} onClose={onClose}>
      <Box>
        <Stack component="form" onSubmit={handleSubmit} noValidate spacing={3}>
          <Card>
            <CardContent>
              <Stack spacing={2.5}>
                <Typography variant="h6">What are you selling?</Typography>
                <TextField
                  label="Title"
                  value={form.title}
                  error={Boolean(fieldErrors.title)}
                  helperText={fieldErrors.title}
                  onChange={(e) => {
                    setForm({ ...form, title: e.target.value })
                    setFieldErrors((old) => ({ ...old, title: undefined }))
                  }}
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
                        required={form.kind === 'wanted'}
                        error={Boolean(fieldErrors.price)}
                        helperText={
                          fieldErrors.price ??
                          (form.kind === 'sale'
                            ? 'Leave blank for price on request.'
                            : undefined)
                        }
                        onChange={(e) => {
                          const value = e.target.value
                          if (/^\d*$/.test(value)) {
                            setForm({ ...form, price: value })
                            setFieldErrors((old) => ({
                              ...old,
                              price: undefined,
                            }))
                          }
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
                <TagInput
                  value={form.tags}
                  onChange={(tags) => setForm({ ...form, tags })}
                />
                <CategoryTree
                  categories={categories}
                  selectedItems={selectedCategories}
                  onChange={(items) => {
                    setSelectedCategories(items)
                    const category = items.at(-1)
                    if (category) setForm((old) => ({ ...old, category }))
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
                    borderColor: fieldErrors.file
                      ? 'error.main'
                      : isDragging
                        ? 'primary.main'
                        : 'divider',
                    borderRadius: 2,
                    p: 4,
                    textAlign: 'center',
                    bgcolor: isDragging ? 'action.hover' : 'background.default',
                  }}
                >
                  <Typography>Drag and drop photo here</Typography>
                  <Typography variant="body2" color="text.secondary">
                    JPEG or PNG - Up to 12 MB and 4096 x 4096 pixels
                  </Typography>
                  {fieldErrors.file && (
                    <Typography color="error" variant="body2">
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
                  error={Boolean(fieldErrors.city)}
                  helperText={fieldErrors.city}
                />
                {locationMessage && (
                  <Alert severity="info">{locationMessage}</Alert>
                )}
              </Stack>
            </CardContent>
          </Card>
          <Button
            type="submit"
            variant="contained"
            size="large"
            disabled={publishState !== 'idle'}
            startIcon={
              showPublishProgress ? (
                <CircularProgress color="inherit" size={18} />
              ) : undefined
            }
          >
            {showPublishProgress
              ? 'Sending'
              : publishState === 'sent'
                ? 'Sent'
                : 'Publish listing'}
          </Button>
        </Stack>
      </Box>
    </AnimatedDrawer>
  )
}
