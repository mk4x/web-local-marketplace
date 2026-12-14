import { useEffect, useRef, useState } from 'react'
import { Navigate } from 'react-router'
import {
  Alert,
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
import { uploadImages } from '../api/listings'
import { validateImageFile } from '../utils/imageValidation'
import { useQuery } from '@tanstack/react-query'
import { getReputation } from '../api/chat'

type FieldErrors = {
  displayName?: string
  email?: string
  password?: string
  avatar?: string
}

export default function ProfilePage({
  user,
}: {
  user: CurrentUser | null | undefined
}) {
  const [form, setForm] = useState({
    email: user?.email ?? '',
    displayName: user?.displayName ?? '',
    bio: user?.bio ?? '',
    password: '',
  })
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
  useEffect(() => {
    if (!user) return
    setForm({
      email: user.email,
      displayName: user.displayName,
      bio: user.bio ?? '',
      password: '',
    })
    setAvatarUrl(user.avatarUrl ?? '')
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
    queryKey: ['reputation', user?.id],
    queryFn: () => getReputation(user!.id),
    enabled: !!user?.id,
  })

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

  async function save() {
    if (!user) return
    setMessage('')
    const nextErrors: FieldErrors = {}
    if (!form.displayName.trim()) {
      nextErrors.displayName = 'Display name is required.'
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
          bio: form.bio,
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
    form.bio !== (user.bio ?? '') ||
    form.password.length > 0 ||
    selectedFile !== null ||
    removeAvatar

  return (
    <Paper sx={{ maxWidth: 640, mx: 'auto', p: { xs: 3, sm: 5 } }}>
      <Stack spacing={3}>
        <div>
          <Typography variant="h4" component="h1">
            Edit profile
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
