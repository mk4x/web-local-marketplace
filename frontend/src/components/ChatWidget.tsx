import { useEffect, useState } from 'react'
import { Link } from 'react-router'
import {
  Avatar,
  Box,
  Button,
  Divider,
  IconButton,
  List,
  ListItemAvatar,
  ListItemButton,
  ListItemText,
  Paper,
  Stack,
  TextField,
  Typography,
} from '@mui/material'
import ArrowBackIcon from '@mui/icons-material/ArrowBack'
import CloseIcon from '@mui/icons-material/Close'
import {
  type Conversation,
  getConversations,
  getMessages,
  type Message,
  sendMessage,
  subscribeMessages,
} from '../api/chat'
import { useQuery } from '@tanstack/react-query'
import { getCurrentUser } from '../api/auth'

type Props = { open: boolean; onClose: () => void }

// opened from the Messages button in the header
export default function ChatWidget({ open, onClose }: Props) {
  const [conversations, setConversations] = useState<Conversation[]>([])
  const [current, setCurrent] = useState<Conversation>()
  const [messages, setMessages] = useState<Message[]>([])
  const [text, setText] = useState('')
  // logged in user, same query as App so it's cached
  const { data: user } = useQuery({
    queryKey: ['current-user'],
    queryFn: getCurrentUser,
  })
  const ME = user?.id ?? ''

  useEffect(() => {
    if (ME) getConversations(ME).then(setConversations)
  }, [ME])

  useEffect(() => {
    if (current) getMessages(current.id).then(setMessages)
  }, [current])

  // new message: reload the list, and add it if that chat is open
  useEffect(() => {
    if (!ME) return
    return subscribeMessages(ME, (m) => {
      getConversations(ME).then(setConversations)
      if (m.conversationId === current?.id) setMessages((old) => [...old, m])
    })
  }, [current, ME])

  if (!ME || !open) return null // not logged in or closed, no chat

  // under the header, so it does not cover the create listing button
  return (
    <Paper
      elevation={8}
      sx={{
        position: 'fixed',
        top: 72,
        right: 24,
        width: 360,
        zIndex: (theme) => theme.zIndex.modal,
      }}
    >
      <Stack direction="row" sx={{ alignItems: 'center', px: 1, py: 0.5 }}>
        {current && (
          <IconButton
            aria-label="Back to conversations"
            onClick={() => setCurrent(undefined)}
          >
            <ArrowBackIcon />
          </IconButton>
        )}
        <Typography variant="h6" sx={{ flex: 1, px: 1 }} noWrap>
          {current ? current.listing.title : 'Messages'}
        </Typography>
        <IconButton aria-label="Close messages" onClick={onClose}>
          <CloseIcon />
        </IconButton>
      </Stack>
      <Divider />

      {!current && (
        <List disablePadding sx={{ maxHeight: 420, overflowY: 'auto' }}>
          {conversations.length === 0 && (
            <Typography color="text.secondary" sx={{ p: 2 }}>
              No messages yet
            </Typography>
          )}
          {conversations.map((c) => (
            <ListItemButton key={c.id} divider onClick={() => setCurrent(c)}>
              <ListItemAvatar>
                <Picture listing={c.listing} />
              </ListItemAvatar>
              <ListItemText
                primary={c.listing.title}
                secondary={`${(c.buyer.id === ME ? c.seller : c.buyer).displayName}: ${c.lastMessage?.body ?? ''}`}
                slotProps={{
                  primary: { noWrap: true },
                  secondary: { noWrap: true },
                }}
              />
            </ListItemButton>
          ))}
        </List>
      )}

      {current && (
        <Box>
          <Button
            component={Link}
            to={`/listings/${current.listing.id}`}
            size="small"
            sx={{ m: 1 }}
          >
            View listing
          </Button>
          <Divider />
          <Stack spacing={1} sx={{ p: 1.5, maxHeight: 320, overflowY: 'auto' }}>
            {messages.map((m) => (
              <Typography
                key={m.id}
                variant="body2"
                sx={{
                  px: 1.5,
                  py: 0.75,
                  maxWidth: '80%',
                  borderRadius: 1,
                  alignSelf: m.senderId === ME ? 'flex-end' : 'flex-start',
                  bgcolor: m.senderId === ME ? 'primary.main' : 'action.hover',
                  color:
                    m.senderId === ME ? 'primary.contrastText' : 'text.primary',
                  whiteSpace: 'pre-wrap',
                }}
              >
                {m.body}
              </Typography>
            ))}
          </Stack>
          <Divider />
          <Stack
            component="form"
            direction="row"
            spacing={1}
            sx={{ p: 1.5 }}
            onSubmit={(e) => {
              e.preventDefault()
              if (text) sendMessage(current.id, ME, text)
              setText('')
            }}
          >
            <TextField
              size="small"
              fullWidth
              placeholder="Write a message"
              value={text}
              onChange={(e) => setText(e.target.value)}
            />
            <Button type="submit" variant="contained">
              Send
            </Button>
          </Stack>
        </Box>
      )}
    </Paper>
  )
}

// first picture of the listing, gray box if it has none
function Picture({ listing }: { listing: Conversation['listing'] }) {
  const url = listing.imageUrls?.[0]
  return (
    <Avatar
      variant="rounded"
      src={url ? '/images/' + url : undefined}
      alt={listing.title}
    />
  )
}
