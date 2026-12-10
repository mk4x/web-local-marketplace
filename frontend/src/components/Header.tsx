import { useState } from 'react'
import { Link, useNavigate } from 'react-router'
import type { CurrentUser } from '../api/auth'
import { logout } from '../api/auth'
import { Avatar, IconButton, Menu, MenuItem, Tooltip } from '@mui/material'

type Props = { onSearch: (text: string) => void; user: CurrentUser | null }

export default function Header({ onSearch, user }: Props) {
  // whats typed right now, app only gets it on submit
  const [text, setText] = useState('')
  const navigate = useNavigate()
  const [menuAnchor, setMenuAnchor] = useState<null | HTMLElement>(null)
  const avatarSrc = user?.avatarUrl
    ? user.avatarUrl.startsWith('http')
      ? user.avatarUrl
      : `/images/${user.avatarUrl}`
    : undefined

  return (
    <header className="flex items-center gap-3 border-b border-gray-300 px-6 py-3">
      <Link to="/" className="font-bold">
        Local Marketplace
      </Link>

      <form
        className="flex-1"
        onSubmit={(event) => {
          event.preventDefault()
          onSearch(text)
          navigate('/')
        }}
      >
        <input
          placeholder="Search listings..."
          value={text}
          onChange={(event) => setText(event.target.value)}
          className="w-full max-w-md rounded border border-gray-300 px-3 py-2"
        />
      </form>

      <Link to="/sell" className="rounded bg-blue-300 px-3 py-2">
        Sell
      </Link>
      {user ? (
        <>
          <Tooltip title={user.displayName}>
            <IconButton
              aria-label="Open profile menu"
              onClick={(event) => setMenuAnchor(event.currentTarget)}
            >
              <Avatar src={avatarSrc} alt={user.displayName} />
            </IconButton>
          </Tooltip>
          <Menu
            anchorEl={menuAnchor}
            open={Boolean(menuAnchor)}
            onClose={() => setMenuAnchor(null)}
          >
            <MenuItem
              onClick={() => {
                setMenuAnchor(null)
                navigate('/profile')
              }}
            >
              Edit profile
            </MenuItem>
            <MenuItem
              onClick={async () => {
                await logout()
                window.location.href = '/'
              }}
            >
              Log out
            </MenuItem>
          </Menu>
        </>
      ) : (
        <Link to="/login" className="rounded bg-blue-300 px-3 py-2">
          Log in / Register
        </Link>
      )}
    </header>
  )
}
