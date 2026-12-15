import {
  Box,
  Card,
  CardActionArea,
  CardContent,
  CardMedia,
  Chip,
  Button,
  Typography,
} from '@mui/material'
import { Link } from 'react-router'

type Props = {
  id: string
  title: string
  kind: string
  price: string | null
  distanceM: number
  thumbnail: string | null
  query?: string
  status?: string
  showDistance?: boolean
  onEdit?: () => void
  navigationFrom?: 'browse' | 'my-listings'
}

export default function ListingCard({
  id,
  title,
  kind,
  price,
  distanceM,
  thumbnail,
  query,
  status,
  showDistance = true,
  onEdit,
  navigationFrom = 'browse',
}: Props) {
  const listingUrl = `/listings/${id}${query ? `?${query}` : ''}`
  return (
    <Card
      sx={{
        height: '100%',
        display: 'flex',
        flexDirection: 'column',
        position: 'relative',
        overflow: 'hidden',
      }}
    >
      {status && status !== 'active' && (
        <Box
          sx={{
            position: 'absolute',
            zIndex: 2,
            top: 24,
            left: -48,
            width: 190,
            py: 0.75,
            bgcolor:
              status === 'sold'
                ? 'error.main'
                : status === 'reserved'
                  ? 'warning.main'
                  : 'grey.700',
            color: 'error.contrastText',
            textAlign: 'center',
            fontWeight: 800,
            letterSpacing: 1,
            transform: 'rotate(-35deg)',
            pointerEvents: 'none',
          }}
        >
          <Typography
            sx={{
              display: 'block',
              color: 'inherit',
              fontSize: '0.75rem',
              fontWeight: 800,
              lineHeight: 1.2,
              letterSpacing: 1,
            }}
          >
            {status.toUpperCase()}
          </Typography>
        </Box>
      )}
      <CardActionArea
        component={Link}
        to={listingUrl}
        state={{ from: navigationFrom }}
        sx={{ height: '100%' }}
      >
        {thumbnail ? (
          <CardMedia
            component="img"
            image={`/images/${thumbnail}`}
            alt=""
            sx={{ aspectRatio: '16 / 10', objectFit: 'cover' }}
          />
        ) : (
          <CardMedia sx={{ aspectRatio: '16 / 10', bgcolor: 'action.hover' }} />
        )}
        <CardContent>
          {status && (
            <Chip
              size="small"
              label={status}
              variant="outlined"
              sx={{ mb: 1 }}
            />
          )}
          <Typography variant="h6" component="h2" noWrap>
            {title}
          </Typography>
          <Typography>
            {kind === 'free'
              ? 'Free'
              : kind === 'trade'
                ? 'Trade'
                : kind === 'wanted'
                  ? price
                    ? `Max price: ${price} kr`
                    : 'No maximum price'
                  : price
                    ? `${price} kr`
                    : 'Price on request'}
          </Typography>
          {showDistance && (
            <Typography variant="body2" color="text.secondary">
              {(distanceM / 1000).toFixed(1)} km away
            </Typography>
          )}
        </CardContent>
      </CardActionArea>
      {onEdit && (
        <Button
          size="small"
          onClick={onEdit}
          sx={{ m: 1, alignSelf: 'flex-start' }}
        >
          Edit listing
        </Button>
      )}
    </Card>
  )
}
