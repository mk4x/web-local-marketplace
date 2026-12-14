import {
  Card,
  CardActionArea,
  CardContent,
  CardMedia,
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
}

export default function ListingCard({
  id,
  title,
  kind,
  price,
  distanceM,
  thumbnail,
  query,
}: Props) {
  const listingUrl = `/listings/${id}${query ? `?${query}` : ''}`
  return (
    <Card sx={{ height: '100%' }}>
      <CardActionArea
        component={Link}
        to={listingUrl}
        state={{ from: 'browse' }}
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
          <Typography variant="body2" color="text.secondary">
            {(distanceM / 1000).toFixed(1)} km away
          </Typography>
        </CardContent>
      </CardActionArea>
    </Card>
  )
}
