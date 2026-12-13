import { useEffect, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import {
  getConversations,
  subscribeMessages,
  subscribeReads,
} from '../api/chat'
import { Link, useNavigate } from 'react-router'
import type { CurrentUser } from '../api/auth'
import { logout } from '../api/auth'
import {
  AppBar,
  Avatar,
  Badge,
  Button,
  IconButton,
  Menu,
  MenuItem,
  TextField,
  Toolbar,
  Tooltip,
} from '@mui/material'
import ChatIcon from '@mui/icons-material/ChatBubbleOutlined'

type Props = { user: CurrentUser | null }

export default function Header({ user }: Props) {
  // whats typed right now, app only gets it on submit
  const [text, setText] = useState('')
  const navigate = useNavigate()
  const [menuAnchor, setMenuAnchor] = useState<null | HTMLElement>(null)
  const avatarSrc = user?.avatarUrl
    ? user.avatarUrl.startsWith('http')
      ? user.avatarUrl
      : `/images/${user.avatarUrl}`
    : undefined

  async function countUnread() {
    if (!user) return 0
    const conversations = await getConversations(user.id)
    let count = 0
    for (const c of conversations) {
      count += c.unreadCount
    }
    return count
  }

  const { data: unread, refetch } = useQuery({
    queryKey: ['unread', user?.id],
    queryFn: countUnread,
    enabled: !!user,
  })
  useEffect(() => {
    if (!user) return
    const stopMessages = subscribeMessages(user.id, () => refetch())
    const stopReads = subscribeReads(user.id, () => refetch())
    return () => {
      stopMessages()
      stopReads()
    }
  }, [user, refetch])

  return (
    <AppBar position="sticky" color="default" elevation={1}>
      <Toolbar sx={{ gap: 2 }}>
        <Button
          component={Link}
          to="/"
          color="inherit"
          sx={{ fontWeight: 700 }}
        >
          Local Marketplace
        </Button>

        <form
          style={{ flex: 1 }}
          onSubmit={(event) => {
            event.preventDefault()
            navigate(`/?q=${encodeURIComponent(text)}`)
          }}
        >
          <TextField
            size="small"
            fullWidth
            placeholder="Search listings..."
            value={text}
            onChange={(event) => setText(event.target.value)}
          />
        </form>

        {user ? (
          <>
            <Button
              component={Link}
              to="/messages"
              color="inherit"
              sx={{
                alignItems: 'center',
                paddingBottom: '8px',
                paddingTop: '6px',
                '& .MuiButton-startIcon': {
                  transform: 'translateY(1px)',
                },
              }}
              startIcon={
                <Badge
                  badgeContent={unread}
                  max={9}
                  color="error"
                  sx={{
                    '& .MuiBadge-badge': {
                      paddingBottom: '2px',
                    },
                  }}
                >
                  <ChatIcon />
                </Badge>
              }
            >
              Messages
            </Button>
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
                onClick={() => {
                  setMenuAnchor(null)
                  navigate('/mylistings')
                }}
              >
                My listings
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
          <Button component={Link} to="/login" variant="outlined">
            Log in / Register
          </Button>
        )}
      </Toolbar>
    </AppBar>
  )
}
