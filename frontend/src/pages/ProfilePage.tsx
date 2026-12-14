import { useEffect, useRef, useState } from 'react'
import { Navigate, useNavigate, useParams } from 'react-router'
import {
  Alert,
  Autocomplete,
  Avatar,
  Box,
  Button,
  CircularProgress,
  IconButton,
  Paper,
  Stack,
  Skeleton,
  TextField,
  Typography,
} from '@mui/material'
import CloseIcon from '@mui/icons-material/Close'
import type { CurrentUser } from '../api/auth'
import { editProfile } from '../api/users'
import { getUser, type UserDetail } from '../api/users'
import { uploadImages } from '../api/listings'
import { validateImageFile } from '../utils/imageValidation'
import { useQuery } from '@tanstack/react-query'
import { getReputation } from '../api/chat'
import GoogleLocationPicker, {
  GoogleLocationMap,
  type MapLocation,
} from '../components/GoogleLocationPicker'

type LocaleOption = { code: string; label: string }

const LOCALE_CODES = [
  'da-dk',
  'de-de',
  'en-au',
  'en-ca',
  'en-gb',
  'en-ie',
  'en-nz',
  'en-us',
  'es-es',
  'es-mx',
  'fi-fi',
  'fr-ca',
  'fr-fr',
  'it-it',
  'ja-jp',
  'ko-kr',
  'nl-nl',
  'no-no',
  'pl-pl',
  'pt-br',
  'pt-pt',
  'sv-se',
  'tr-tr',
  'uk-ua',
  'zh-cn',
  'zh-tw',
]

const LOCALE_OPTIONS: LocaleOption[] = LOCALE_CODES.map((code) => ({
  code,
  label: capitalize(
    new Intl.DisplayNames([code], { type: 'language' }).of(code) ?? code,
  ),
}))

function capitalize(value: string) {
  return value.charAt(0).toUpperCase() + value.slice(1)
}

type CountryOption = { code: string; name: string; callingCode: string }

const COUNTRY_OPTIONS: CountryOption[] = [
  ['AU', 'Australia', '+61'],
  ['AT', 'Austria', '+43'],
  ['BE', 'Belgium', '+32'],
  ['BR', 'Brazil', '+55'],
  ['CA', 'Canada', '+1'],
  ['CH', 'Switzerland', '+41'],
  ['CN', 'China', '+86'],
  ['CZ', 'Czechia', '+420'],
  ['DE', 'Germany', '+49'],
  ['DK', 'Denmark', '+45'],
  ['ES', 'Spain', '+34'],
  ['FI', 'Finland', '+358'],
  ['FR', 'France', '+33'],
  ['GB', 'United Kingdom', '+44'],
  ['GR', 'Greece', '+30'],
  ['IE', 'Ireland', '+353'],
  ['IN', 'India', '+91'],
  ['IS', 'Iceland', '+354'],
  ['IT', 'Italy', '+39'],
  ['JP', 'Japan', '+81'],
  ['KR', 'South Korea', '+82'],
  ['LU', 'Luxembourg', '+352'],
  ['MX', 'Mexico', '+52'],
  ['NL', 'Netherlands', '+31'],
  ['NO', 'Norway', '+47'],
  ['NZ', 'New Zealand', '+64'],
  ['PL', 'Poland', '+48'],
  ['PT', 'Portugal', '+351'],
  ['RO', 'Romania', '+40'],
  ['SE', 'Sweden', '+46'],
  ['TR', 'Türkiye', '+90'],
  ['UA', 'Ukraine', '+380'],
  ['US', 'United States', '+1'],
].map(([code, name, callingCode]) => ({ code, name, callingCode }))

function findPhoneCountry(phone: string | null | undefined) {
  const match = COUNTRY_OPTIONS.filter(({ callingCode }) =>
    phone?.startsWith(callingCode),
  ).sort((a, b) => b.callingCode.length - a.callingCode.length)[0]
  return match ?? COUNTRY_OPTIONS.find(({ code }) => code === 'DK')!
}

function splitPhoneNumber(
  phone: string | null | undefined,
  country: CountryOption,
) {
  return phone?.startsWith(country.callingCode)
    ? phone.slice(country.callingCode.length)
    : ''
}

function humanLocale(locale: string) {
  return capitalize(
    new Intl.DisplayNames([locale], { type: 'language' }).of(locale) ?? locale,
  )
}

const DEFAULT_LOCATION: MapLocation = { lat: 55.6761, lng: 12.5683 }

type FieldErrors = {
  displayName?: string
  email?: string
  phone?: string
  locale?: string
  location?: string
  password?: string
  avatar?: string
}

export default function ProfilePage({
  user,
}: {
  user: CurrentUser | null | undefined
}) {
  const { id: profileId } = useParams()
  const [form, setForm] = useState({
    email: user?.email ?? '',
    displayName: user?.displayName ?? '',
    bio: user?.bio ?? '',
    locale: user?.locale ?? 'da-dk',
    password: '',
  })
  const [phoneCountry, setPhoneCountry] = useState<CountryOption>(
    findPhoneCountry(user?.phone),
  )
  const [phoneLocal, setPhoneLocal] = useState(() =>
    splitPhoneNumber(user?.phone, findPhoneCountry(user?.phone)),
  )
  const [profileLocation, setProfileLocation] = useState<MapLocation>(
    user?.lat != null && user.lon != null
      ? { lat: user.lat, lng: user.lon }
      : DEFAULT_LOCATION,
  )
  const [locationMode, setLocationMode] = useState<
    'unchanged' | 'set' | 'clear'
  >('unchanged')
  const [avatarUrl, setAvatarUrl] = useState(user?.avatarUrl ?? '')
  const [selectedFile, setSelectedFile] = useState<File | null>(null)
  const [previewUrl, setPreviewUrl] = useState('')
  const [removeAvatar, setRemoveAvatar] = useState(false)
  const [isDragging, setIsDragging] = useState(false)
  const [message, setMessage] = useState('')
  const [fieldErrors, setFieldErrors] = useState<FieldErrors>({})
  const [saveState, setSaveState] = useState<'idle' | 'sent'>('idle')
  const [showSaveProgress, setShowSaveProgress] = useState(false)
  const saveCleanupRef = useRef<(() => void) | null>(null)
  const { data: viewedProfile, isPending: profilePending } = useQuery({
    queryKey: ['user-profile', profileId],
    queryFn: () => getUser(profileId!),
    enabled: !!profileId,
  })
  useEffect(() => {
    if (!user) return
    setForm({
      email: user.email,
      displayName: user.displayName,
      bio: user.bio ?? '',
      locale: user.locale ?? 'da-dk',
      password: '',
    })
    const country = findPhoneCountry(user.phone)
    setPhoneCountry(country)
    setPhoneLocal(splitPhoneNumber(user.phone, country))
    setAvatarUrl(user.avatarUrl ?? '')
    setProfileLocation(
      user.lat != null && user.lon != null
        ? { lat: user.lat, lng: user.lon }
        : DEFAULT_LOCATION,
    )
    setLocationMode('unchanged')
    setRemoveAvatar(false)
    setFieldErrors({})
  }, [user])
  useEffect(
    () => () => {
      if (previewUrl) URL.revokeObjectURL(previewUrl)
    },
    [previewUrl],
  )

  const { data: rep } = useQuery({
    queryKey: ['reputation', profileId ?? user?.id],
    queryFn: () => getReputation((profileId ?? user?.id)!),
    enabled: !!(profileId ?? user?.id),
  })

  const phoneDigits = phoneLocal.replace(/\D/g, '')
  const phoneValue = phoneDigits
    ? `${phoneCountry.callingCode}${phoneDigits}`
    : ''

  useEffect(() => () => saveCleanupRef.current?.(), [])
  if (user === undefined)
    return (
      <Stack spacing={2}>
        <Skeleton variant="rounded" animation="wave" height={100} />
        <Skeleton variant="rounded" animation="wave" height={56} />
        <Skeleton variant="rounded" animation="wave" height={120} />
      </Stack>
    )
  if (user === null) return <Navigate to="/login" replace />
  if (profileId) {
    if (profilePending) return <ProfileSkeleton />
    if (!viewedProfile) return <Typography>User profile not found.</Typography>
    return <PublicProfile profile={viewedProfile} reputation={rep} />
  }

  async function save() {
    if (!user) return
    setMessage('')
    const nextErrors: FieldErrors = {}
    if (!form.displayName.trim()) {
      nextErrors.displayName = 'Display name is required.'
    }
    if (!form.locale.trim()) {
      nextErrors.locale = 'Locale is required.'
    } else if (!/^[a-z]{2}(?:-[A-Z]{2}|-[a-z]{2})$/.test(form.locale.trim())) {
      nextErrors.locale = 'Use a locale such as da-dk or en-US.'
    }
    if (phoneLocal.trim() && !/^[0-9\s().-]+$/.test(phoneLocal)) {
      nextErrors.phone = 'Use digits, spaces, parentheses, or hyphens only.'
    } else if (
      phoneLocal.trim() &&
      (phoneDigits.length < 4 || phoneDigits.length > 14)
    ) {
      nextErrors.phone = 'Enter a local number with 4 to 14 digits.'
    } else if (phoneValue && phoneValue.length > 15) {
      nextErrors.phone = 'This phone number is too long.'
    }
    const hasLocation = locationMode === 'set'
    const lon = profileLocation.lng
    const lat = profileLocation.lat
    if (hasLocation && (!Number.isFinite(lon) || lon < -180 || lon > 180)) {
      nextErrors.location = 'Longitude must be between -180 and 180.'
    } else if (
      hasLocation &&
      (!Number.isFinite(lat) || lat < -90 || lat > 90)
    ) {
      nextErrors.location = 'Latitude must be between -90 and 90.'
    }
    if (!user.isGoogleUser) {
      if (!form.email.trim()) {
        nextErrors.email = 'Email is required.'
      } else if (!/^\S+@\S+\.\S+$/.test(form.email.trim())) {
        nextErrors.email = 'Enter a valid email address.'
      }
      if (form.password && form.password.length < 8) {
        nextErrors.password = 'Password must be at least 8 characters.'
      }
    }
    setFieldErrors(nextErrors)
    if (Object.keys(nextErrors).length > 0) return
    saveCleanupRef.current?.()
    const currentUser = user
    setSaveState('sent')
    setShowSaveProgress(false)
    let requestInFlight = false
    let delivered = false
    let uploadedAvatar: string | undefined
    const progressTimer = window.setTimeout(
      () => setShowSaveProgress(true),
      2000,
    )

    async function attemptSave() {
      if (requestInFlight || delivered) return
      requestInFlight = true
      try {
        if (selectedFile && !uploadedAvatar) {
          uploadedAvatar = (await uploadImages('avatars', [selectedFile]))[0]
        }
        const updated = await editProfile({
          userId: currentUser.id,
          expectedVersion: currentUser.version,
          displayName: form.displayName.trim(),
          phone: phoneValue,
          bio: form.bio,
          locale: form.locale.trim(),
          ...(hasLocation ? { lon, lat } : {}),
          clearLocation: locationMode === 'clear',
          ...(currentUser.isGoogleUser
            ? {}
            : {
                email: form.email.trim(),
                password: form.password || undefined,
              }),
          ...(uploadedAvatar ? { avatarUrl: uploadedAvatar } : {}),
          ...(removeAvatar ? { removeAvatar: true } : {}),
        })
        delivered = true
        cleanup()
        setShowSaveProgress(false)
        setSaveState('idle')
        if (updated?.avatarUrl) setAvatarUrl(updated.avatarUrl)
        setMessage('Profile updated successfully.')
        window.location.reload()
      } catch {
        requestInFlight = false
        if (!navigator.onLine) return
        cleanup()
        setSaveState('idle')
      }
    }

    function cleanup() {
      window.clearTimeout(progressTimer)
      window.removeEventListener('online', attemptSave)
      saveCleanupRef.current = null
    }

    window.addEventListener('online', attemptSave)
    saveCleanupRef.current = cleanup
    void attemptSave()
  }

  async function chooseFile(file: File | undefined) {
    if (!file) return
    setFieldErrors((old) => ({ ...old, avatar: undefined }))
    const validationError = await validateImageFile(file)
    if (validationError) {
      setFieldErrors((old) => ({
        ...old,
        avatar: validationError.replace('Images', 'Profile pictures'),
      }))
      return
    }
    setSelectedFile(file)
    setPreviewUrl(URL.createObjectURL(file))
    setRemoveAvatar(false)
  }

  const hasChanges =
    form.email !== user.email ||
    form.displayName !== user.displayName ||
    phoneValue !== (user.phone ?? '') ||
    form.bio !== (user.bio ?? '') ||
    form.locale !== (user.locale ?? 'da-dk') ||
    locationMode !== 'unchanged' ||
    form.password.length > 0 ||
    selectedFile !== null ||
    removeAvatar

  return (
    <Paper sx={{ maxWidth: 640, mx: 'auto', p: { xs: 3, sm: 5 } }}>
      <Stack spacing={3}>
        <div>
          <Typography variant="h4" component="h1">
            Your profile
          </Typography>
          <Typography color="text.secondary">
            Keep your marketplace profile up to date.
          </Typography>
        </div>
        {rep && rep.total > 0 && (
          <Stack direction="row" spacing={2} sx={{ alignItems: 'center' }}>
            <Typography variant="h6">
              {rep.percent}% positive reviews
            </Typography>
            <Typography color="text.secondary">
              Positive: {rep.up} - Negative: {rep.down}
            </Typography>
          </Stack>
        )}
        <Stack spacing={1.5}>
          <Stack direction="row" spacing={2} sx={{ alignItems: 'center' }}>
            <Box sx={{ position: 'relative', display: 'inline-flex' }}>
              <Avatar
                src={
                  previewUrl ||
                  (avatarUrl
                    ? avatarUrl.startsWith('http')
                      ? avatarUrl
                      : `/images/${avatarUrl}`
                    : undefined)
                }
                sx={{ width: 72, height: 72 }}
              />
              {(previewUrl || avatarUrl) && (
                <IconButton
                  aria-label="Remove selected profile picture"
                  onClick={() => {
                    setSelectedFile(null)
                    setPreviewUrl('')
                    setAvatarUrl('')
                    setRemoveAvatar(true)
                  }}
                  size="small"
                  sx={{
                    position: 'absolute',
                    top: -10,
                    right: -10,
                    color: 'error.main',
                    bgcolor: 'background.paper',
                    '&:hover': { bgcolor: 'error.50' },
                  }}
                >
                  <CloseIcon fontSize="small" />
                </IconButton>
              )}
            </Box>
            <Typography color="text.secondary">
              JPEG or PNG, up to 12 MB and 4096 x 4096 pixels.
            </Typography>
          </Stack>
          <Box
            onDragOver={(event) => {
              event.preventDefault()
              setIsDragging(true)
            }}
            onDragLeave={() => setIsDragging(false)}
            onDrop={(event) => {
              event.preventDefault()
              setIsDragging(false)
              void chooseFile(event.dataTransfer.files[0])
            }}
            sx={{
              border: '2px dashed',
              borderColor: fieldErrors.avatar
                ? 'error.main'
                : isDragging
                  ? 'primary.main'
                  : 'divider',
              borderRadius: 2,
              p: 2,
              textAlign: 'center',
              bgcolor: isDragging ? 'action.hover' : 'background.paper',
            }}
          >
            <Typography>Drag and drop a profile picture here</Typography>
            {fieldErrors.avatar && (
              <Typography color="error" variant="body2">
                {fieldErrors.avatar}
              </Typography>
            )}
            <Button component="label" variant="outlined" sx={{ mt: 1 }}>
              Choose from your files
              <input
                hidden
                type="file"
                accept="image/jpeg,image/png"
                onChange={(event) => void chooseFile(event.target.files?.[0])}
              />
            </Button>
          </Box>
        </Stack>
        <TextField
          label="Display name"
          value={form.displayName}
          error={Boolean(fieldErrors.displayName)}
          helperText={fieldErrors.displayName}
          onChange={(e) => {
            setForm({ ...form, displayName: e.target.value })
            setFieldErrors((old) => ({ ...old, displayName: undefined }))
          }}
          required
        />
        <TextField
          label="Bio"
          value={form.bio}
          onChange={(e) => setForm({ ...form, bio: e.target.value })}
          multiline
          minRows={4}
          slotProps={{ htmlInput: { maxLength: 2000 } }}
          helperText={`${form.bio.length}/2000`}
        />
        <Stack direction={{ xs: 'column', sm: 'row' }} spacing={2}>
          <Autocomplete
            options={COUNTRY_OPTIONS}
            value={phoneCountry}
            fullWidth
            getOptionLabel={(option) =>
              `${option.name} (${option.callingCode})`
            }
            isOptionEqualToValue={(option, value) => option.code === value.code}
            onChange={(_, option) => {
              if (!option) return
              setPhoneCountry(option)
              setFieldErrors((old) => ({ ...old, phone: undefined }))
            }}
            renderInput={(params) => (
              <TextField {...params} label="Country code" />
            )}
          />
          <TextField
            label="Local phone number"
            value={phoneLocal}
            fullWidth
            error={Boolean(fieldErrors.phone)}
            helperText={
              fieldErrors.phone ?? 'Optional; do not include the country code'
            }
            onChange={(e) => {
              setPhoneLocal(e.target.value)
              setFieldErrors((old) => ({ ...old, phone: undefined }))
            }}
          />
        </Stack>
        <Autocomplete
          options={LOCALE_OPTIONS}
          value={
            LOCALE_OPTIONS.find((option) => option.code === form.locale) ?? null
          }
          getOptionLabel={(option) => option.label}
          filterOptions={(options, state) =>
            options.filter((option) =>
              `${option.label} ${option.code}`
                .toLowerCase()
                .includes(state.inputValue.toLowerCase()),
            )
          }
          isOptionEqualToValue={(option, value) => option.code === value.code}
          onChange={(_, option) => {
            setForm({ ...form, locale: option?.code ?? '' })
            setFieldErrors((old) => ({ ...old, locale: undefined }))
          }}
          renderInput={(params) => (
            <TextField
              {...params}
              label="Locale"
              required
              error={Boolean(fieldErrors.locale)}
              helperText={
                fieldErrors.locale ?? 'Choose your language and region'
              }
            />
          )}
        />
        <Stack spacing={1.5}>
          <Typography variant="subtitle1">Home location</Typography>
          <GoogleLocationPicker
            value={profileLocation}
            onChange={(location) => {
              setProfileLocation(location)
              setLocationMode('set')
              setFieldErrors((old) => ({ ...old, location: undefined }))
            }}
            error={Boolean(fieldErrors.location)}
            helperText={
              fieldErrors.location ??
              (locationMode === 'unchanged' &&
              user.lon == null &&
              user.lat == null
                ? 'Optional; search for an address or click the map to add one.'
                : undefined)
            }
          />
          {(locationMode === 'set' ||
            (user.lon != null && user.lat != null)) && (
            <Button
              size="small"
              onClick={() => setLocationMode('clear')}
              sx={{ alignSelf: 'flex-start' }}
            >
              Remove home location
            </Button>
          )}
        </Stack>
        <TextField
          label="Email"
          value={form.email}
          disabled={user.isGoogleUser}
          error={Boolean(fieldErrors.email)}
          onChange={(e) => {
            setForm({ ...form, email: e.target.value })
            setFieldErrors((old) => ({ ...old, email: undefined }))
          }}
          helperText={
            fieldErrors.email ??
            (user.isGoogleUser
              ? 'Google manages your email address.'
              : undefined)
          }
        />
        <TextField
          label="New password"
          type="password"
          value={form.password}
          disabled={user.isGoogleUser}
          error={Boolean(fieldErrors.password)}
          onChange={(e) => {
            setForm({ ...form, password: e.target.value })
            setFieldErrors((old) => ({ ...old, password: undefined }))
          }}
          helperText={
            fieldErrors.password ??
            (user.isGoogleUser
              ? 'Google accounts do not use a local password.'
              : 'Leave blank to keep your current password.')
          }
        />
        {message && <Alert severity="success">{message}</Alert>}
        <Button
          variant="contained"
          size="large"
          onClick={save}
          disabled={!hasChanges || saveState !== 'idle'}
          startIcon={
            showSaveProgress ? (
              <CircularProgress color="inherit" size={18} />
            ) : undefined
          }
        >
          {showSaveProgress
            ? 'Sending'
            : saveState === 'sent'
              ? 'Sent'
              : 'Save changes'}
        </Button>
      </Stack>
    </Paper>
  )
}

function ProfileSkeleton() {
  return (
    <Stack spacing={2}>
      <Skeleton variant="rounded" animation="wave" height={120} />
      <Skeleton variant="rounded" animation="wave" height={56} />
      <Skeleton variant="rounded" animation="wave" height={120} />
    </Stack>
  )
}

function PublicProfile({
  profile,
  reputation,
}: {
  profile: UserDetail
  reputation:
    | { up: number; down: number; total: number; percent: number | null }
    | undefined
}) {
  const navigate = useNavigate()
  const avatar = profile.avatarUrl
    ? profile.avatarUrl.startsWith('http')
      ? profile.avatarUrl
      : `/images/${profile.avatarUrl}`
    : undefined

  return (
    <Paper sx={{ maxWidth: 640, mx: 'auto', p: { xs: 3, sm: 5 } }}>
      <Stack spacing={3}>
        <Stack direction="row" spacing={2} sx={{ alignItems: 'center' }}>
          <Avatar
            src={avatar}
            alt={profile.displayName}
            sx={{ width: 96, height: 96 }}
          />
          <Stack>
            <Typography variant="h4">{profile.displayName}</Typography>
          </Stack>
        </Stack>
        <Stack spacing={1}>
          <Typography variant="h6">About</Typography>
          <Paper variant="outlined" sx={{ p: 2 }}>
            <Typography sx={{ whiteSpace: 'pre-wrap' }}>
              {profile.bio || 'No bio provided.'}
            </Typography>
          </Paper>
        </Stack>
        <Stack spacing={1}>
          <Typography variant="h6">Contact information</Typography>
          <ContactRow label="Email" value={profile.email || 'Not provided'} />
          <ContactRow label="Phone" value={profile.phone || 'Not provided'} />
          <ContactRow label="Locale" value={humanLocale(profile.locale)} />
        </Stack>
        <Stack spacing={1}>
          <Typography variant="h6">Location</Typography>
          {profile.lon == null || profile.lat == null ? (
            <Typography color="text.secondary">Not provided.</Typography>
          ) : (
            <GoogleLocationMap value={{ lat: profile.lat, lng: profile.lon }} />
          )}
        </Stack>
        <Stack spacing={1}>
          <Typography variant="h6">Reputation</Typography>
          {reputation && reputation.total > 0 ? (
            <Typography>
              {reputation.percent}% positive reviews · {reputation.up} positive
              · {reputation.down} negative ({reputation.total} total)
            </Typography>
          ) : (
            <Typography color="text.secondary">No reviews yet.</Typography>
          )}
        </Stack>
        <Button onClick={() => navigate(-1)} variant="outlined">
          Back
        </Button>
      </Stack>
    </Paper>
  )
}

function ContactRow({ label, value }: { label: string; value: string }) {
  return (
    <Stack direction="row" spacing={1} sx={{ alignItems: 'baseline' }}>
      <Typography color="text.secondary" sx={{ minWidth: 76, fontWeight: 600 }}>
        {label}:
      </Typography>
      <Typography sx={{ overflowWrap: 'anywhere' }}>{value}</Typography>
    </Stack>
  )
}
