import { useState } from 'react'
import { Link, useNavigate } from 'react-router'
import type { CurrentUser } from '../api/auth'
import { logout } from '../api/auth'

type Props = { onSearch: (text: string) => void; user: CurrentUser | null }

const buttonClass = 'rounded bg-blue-300 px-3 py-2'

export default function Header({ onSearch, user }: Props) {
  // whats typed right now, app only gets it on submit
  const [text, setText] = useState('')
  const navigate = useNavigate()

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

      <Link to="/sell" className={buttonClass}>
        Sell
      </Link>
      {user ? (
        <>
          <Link to="/profile" className={buttonClass}>
            {user.displayName}
          </Link>
          <button
            className={buttonClass}
            onClick={async () => {
              await logout()
              window.location.href = '/'
            }}
          >
            Log out
          </button>
        </>
      ) : (
        <Link to="/auth" className={buttonClass}>Log in / Register</Link>
      )}
    </header>
  )
}
