import { useEffect, useState } from 'react'
import { Navigate } from 'react-router'
import {
  Alert,
  Avatar,
  Box,
  Button,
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
  const [error, setError] = useState('')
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
  }, [user])
  useEffect(
    () => () => {
      if (previewUrl) URL.revokeObjectURL(previewUrl)
    },
    [previewUrl],
  )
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
    setError('')
    setMessage('')
    try {
      const paths = selectedFile
        ? await uploadImages('avatars', [selectedFile])
        : []
      const updated = await editProfile({
        userId: user.id,
        expectedVersion: user.version,
        displayName: form.displayName.trim(),
        bio: form.bio,
        ...(user.isGoogleUser
          ? {}
          : { email: form.email.trim(), password: form.password || undefined }),
        ...(paths[0] ? { avatarUrl: paths[0] } : {}),
        ...(removeAvatar ? { removeAvatar: true } : {}),
      })
      if (updated?.avatarUrl) setAvatarUrl(updated.avatarUrl)
      setMessage('Profile updated successfully.')
      window.location.reload()
    } catch (e) {
      setError(
        e instanceof Error ? e.message : 'Could not update your profile.',
      )
    }
    if (file.size > maxBytes) {
      setError('Profile pictures must be 12 MB or smaller.')
      return
    }
    const header = new Uint8Array(await file.slice(0, 4).arrayBuffer())
    const isPng =
      header.length === 4 &&
      header[0] === 0x89 &&
      header[1] === 0x50 &&
      header[2] === 0x4e &&
      header[3] === 0x47
    const isJpeg =
      header.length >= 3 &&
      header[0] === 0xff &&
      header[1] === 0xd8 &&
      header[2] === 0xff
    if (
      (file.type === 'image/png' && !isPng) ||
      (file.type === 'image/jpeg' && !isJpeg)
    ) {
      setError('This file is not a valid JPEG or PNG image.')
      return
    }
    const objectUrl = URL.createObjectURL(file)
    const image = new Image()
    image.onload = () => {
      URL.revokeObjectURL(objectUrl)
      if (image.width > 4096 || image.height > 4096) {
        setError(
          `Profile pictures must be 4096 x 4096 pixels or smaller. ` +
            `This image is ${image.width} x ${image.height}.`,
        )
        return
      }
      setSelectedFile(file)
      setPreviewUrl(URL.createObjectURL(file))
      setRemoveAvatar(false)
    }
    image.onerror = () => {
      URL.revokeObjectURL(objectUrl)
      setError(
        'We could not read this image. Please choose a valid JPEG or PNG file.',
      )
    }
    image.src = objectUrl
  }

  async function chooseFile(file: File | undefined) {
    if (!file) return
    setError('')
    const validationError = await validateImageFile(file)
    if (validationError) {
      setError(validationError.replace('Images', 'Profile pictures'))
      return
    }
    setSelectedFile(file)
    setPreviewUrl(URL.createObjectURL(file))
    setRemoveAvatar(false)
  }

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
              borderColor: isDragging ? 'primary.main' : 'divider',
              borderRadius: 2,
              p: 2,
              textAlign: 'center',
              bgcolor: isDragging ? 'action.hover' : 'background.paper',
            }}
          >
            <Typography>Drag and drop a profile picture here</Typography>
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
          onChange={(e) => setForm({ ...form, displayName: e.target.value })}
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
          onChange={(e) => setForm({ ...form, email: e.target.value })}
          helperText={
            user.isGoogleUser ? 'Google manages your email address.' : undefined
          }
        />
        <TextField
          label="New password"
          type="password"
          value={form.password}
          disabled={user.isGoogleUser}
          onChange={(e) => setForm({ ...form, password: e.target.value })}
          helperText={
            user.isGoogleUser
              ? 'Google accounts do not use a local password.'
              : 'Leave blank to keep your current password.'
          }
        />
        {error && <Alert severity="error">{error}</Alert>}
        {message && <Alert severity="success">{message}</Alert>}
        <Button variant="contained" size="large" onClick={save}>
          Save changes
        </Button>
      </Stack>
    </Paper>
  )
}
