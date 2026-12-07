import { Link } from 'react-router'

type Props = {
  id: string
  title: string
  price: string | null
  distanceM: number
  thumbnail: string | null
}

export default function ListingCard({
  id,
  title,
  price,
  distanceM,
  thumbnail,
}: Props) {
  return (
    <Link
      to={`/listings/${id}`}
      className="flex flex-col gap-1 rounded border border-gray-300 p-3 hover:shadow"
    >
      <p className="font-semibold">{title}</p>
      <p>{price ? price + ' kr' : 'Free'}</p>
      <p className="text-sm text-gray-600">
        {(distanceM / 1000).toFixed(1)} km away
      </p>
      <img
        src={'/images/' + thumbnail}
        alt=""
        className="h-32 w-full rounded object-cover"
      />
    </Link>
  )
}
