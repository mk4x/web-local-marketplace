import { Avatar, Box, Typography } from '@mui/material'
import { Link } from 'react-router'

export default function UserReference({
  id,
  displayName,
  avatarUrl,
  size = 40,
  avatarVariant = 'circular',
}: {
  id: string
  displayName: string
  avatarUrl?: string | null
  size?: number
  avatarVariant?: 'circular' | 'rounded'
}) {
  const src = avatarUrl
    ? avatarUrl.startsWith('http')
      ? avatarUrl
      : `/images/${avatarUrl}`
    : undefined

  return (
    <Box
      component={Link}
      to={`/users/${id}`}
      sx={{
        display: 'inline-flex',
        alignItems: 'center',
        gap: 1,
        width: 'fit-content',
        maxWidth: '100%',
        px: 1,
        py: 0.5,
        mx: -1,
        borderRadius: 1,
        color: 'inherit',
        textDecoration: 'none',
        '&:hover': { bgcolor: 'action.hover' },
      }}
    >
      <Avatar
        variant={avatarVariant}
        src={src}
        alt={displayName}
        sx={{
          width: size,
          height: size,
          ...(avatarVariant === 'rounded' && { borderRadius: 1.5 }),
        }}
      />
      <Typography variant={size <= 32 ? 'body2' : 'body1'} noWrap>
        {displayName}
      </Typography>
    </Box>
  )
}
