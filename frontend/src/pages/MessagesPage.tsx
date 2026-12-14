import { Fragment, useEffect, useMemo, useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router'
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
import CircleIcon from '@mui/icons-material/Circle'
import RadioButtonUncheckedIcon from '@mui/icons-material/RadioButtonUnchecked'
import TaskAltIcon from '@mui/icons-material/TaskAlt'
import ThumbUpIcon from '@mui/icons-material/ThumbUp'
import ThumbDownIcon from '@mui/icons-material/ThumbDown'
import {
  type Conversation,
  getConversations,
  getMessages,
  getReputation,
  markRead,
  MESSAGE_PAGE,
  type Message,
  type Reputation,
  sendMessage,
  subscribeMessages,
  subscribeReads,
  submitReview,
} from '../api/chat'
import { useQueries, useQuery, useQueryClient } from '@tanstack/react-query'
import { getCurrentUser } from '../api/auth'

export default function MessagesPage() {
  const { id } = useParams()
  const navigate = useNavigate()
  const qc = useQueryClient()
  const [conversations, setConversations] = useState<Conversation[]>([])
  const [messages, setMessages] = useState<Message[]>([])
  const [text, setText] = useState('')
  const [reviewBusy, setReviewBusy] = useState(false)
  const { data: user } = useQuery({
    queryKey: ['current-user'],
    queryFn: getCurrentUser,
  })
  const ME = user?.id ?? ''
  const current = conversations.find((c) => c.id === id)

  useEffect(() => {
    if (ME) getConversations(ME).then(setConversations)
  }, [ME])

  const otherIds = useMemo(
    () =>
      Array.from(
        new Set(
          conversations.map((c) =>
            c.buyer.id === ME ? c.seller.id : c.buyer.id,
          ),
        ),
      ),
    [conversations, ME],
  )

  const repQueries = useQueries({
    queries: otherIds.map((uid) => ({
      queryKey: ['reputation', uid],
      queryFn: () => getReputation(uid),
      enabled: !!uid,
    })),
  })

  const repByUser = useMemo(() => {
    const m = new Map<string, Reputation>()
    repQueries.forEach((q, i) => {
      if (q.data) m.set(otherIds[i], q.data)
    })
    return m
  }, [repQueries, otherIds])

  function repLabel(uid: string) {
    const r = repByUser.get(uid)
    if (!r || r.total === 0 || r.percent === null) return null
    return `${r.percent}% 👍 (${r.total} review${r.total === 1 ? '' : 's'})`
  }

  const [hasOlder, setHasOlder] = useState(false)

  useEffect(() => {
    if (!id) return
    let stale = false
    getMessages(id).then((page) => {
      if (stale) return
      setMessages(page)
      setHasOlder(page.length === MESSAGE_PAGE)
    })
    markRead(id)
    return () => {
      stale = true
    }
  }, [id])

  async function loadOlder() {
    const oldest = messages[0]
    if (!id || !oldest) return
    const page = await getMessages(id, oldest.id)
    setMessages((old) => (old[0]?.id === oldest.id ? [...page, ...old] : old))
    setHasOlder(page.length === MESSAGE_PAGE)
  }

  useEffect(() => {
    if (!ME) return
    return subscribeMessages(ME, (m) => {
      getConversations(ME).then(setConversations)
      if (m.conversationId !== id) return
      if (current?.listing.status === 'sold') return
      setMessages((old) => (old.some((o) => o.id === m.id) ? old : [...old, m]))
      if (m.senderId !== ME) markRead(id)
    })
  }, [id, ME, current?.listing.status])

  useEffect(() => {
    if (!ME) return
    return subscribeReads(ME, () => getConversations(ME).then(setConversations))
  }, [ME])

  const seenAt = current?.otherLastReadAt
  function lastActivity(c: Conversation) {
    if (!c.lastMessage) return 0
    return Date.parse(c.lastMessage.createdAt)
  }
  const sorted = [...conversations]
  sorted.sort((a, b) => lastActivity(b) - lastActivity(a))

  function weight(c: Conversation) {
    if (c.unreadCount > 0) return 'bold'
    return 'normal'
  }

  function statusIcon(m: Message) {
    if (m.id.startsWith('sending-')) {
      return <RadioButtonUncheckedIcon sx={{ fontSize: 14 }} />
    }
    if (seenAt && Date.parse(seenAt) >= Date.parse(m.createdAt)) {
      return <CircleIcon sx={{ fontSize: 14 }} color="primary" />
    }
    return <TaskAltIcon sx={{ fontSize: 14 }} />
  }

  function send(conversationId: string) {
    if (current?.listing.status === 'sold') return
    const temp = {
      id: 'sending-' + Date.now(),
      senderId: ME,
      conversationId,
      body: text,
      createdAt: new Date().toISOString(),
    }
    setMessages((old) => [...old, temp])
    setText('')
    sendMessage(conversationId, ME, temp.body).then((real) => {
      setMessages((old) => {
        const withoutTemp = old.filter((o) => o.id !== temp.id)
        const alreadyThere = withoutTemp.some((o) => o.id === real.id)
        if (alreadyThere) return withoutTemp
        return [...withoutTemp, real]
      })
    })
  }

  async function handleReview(thumbsUp: boolean) {
    if (!current || reviewBusy) return
    setReviewBusy(true)
    try {
      await submitReview(current.id, thumbsUp)
      const updated = await getConversations(ME)
      setConversations(updated)
      const otherId =
        current.buyer.id === ME ? current.seller.id : current.buyer.id
      await qc.invalidateQueries({ queryKey: ['reputation', otherId] })
    } finally {
      setReviewBusy(false)
    }
  }

  if (!user) {
    return <Typography>Log in to see your messages</Typography>
  }

  const isDone = current?.listing.status === 'sold'
  const myReview = current?.myReview ?? null

  return (
    <Paper sx={{ display: 'flex', height: 'calc(100vh - 140px)' }}>
      <Box
        sx={{
          width: { xs: '100%', md: 340 },
          display: { xs: id ? 'none' : 'block', md: 'block' },
          borderRight: 1,
          borderColor: 'divider',
          overflowY: 'auto',
        }}
      >
        <Typography variant="h6" sx={{ p: 2 }}>
          Messages
        </Typography>
        <Divider />
        <List disablePadding>
          {conversations.length === 0 && (
            <Typography color="text.secondary" sx={{ p: 2 }}>
              No messages yet
            </Typography>
          )}
          {sorted.map((c) => {
            const other = c.buyer.id === ME ? c.seller : c.buyer
            const label = repLabel(other.id)
            return (
              <ListItemButton
                key={c.id}
                divider
                selected={c.id === id}
                onClick={() => navigate(`/messages/${c.id}`)}
              >
                <ListItemAvatar>
                  <Avatar
                    variant="rounded"
                    src={
                      c.listing.imageUrls?.[0] &&
                      '/images/' + c.listing.imageUrls[0]
                    }
                    alt={c.listing.title}
                  />
                </ListItemAvatar>
                <ListItemText
                  primary={c.listing.title}
                  secondary={
                    <span>
                      {other.displayName}
                      {label ? ` · ${label}` : ''}
                      {': '}
                      {c.lastMessage?.body ?? ''}
                    </span>
                  }
                  slotProps={{
                    primary: {
                      noWrap: true,
                      sx: { fontWeight: weight(c) },
                    },
                    secondary: {
                      noWrap: true,
                      sx: { fontWeight: weight(c) },
                    },
                  }}
                />
              </ListItemButton>
            )
          })}
        </List>
      </Box>

      <Box
        sx={{
          flex: 1,
          display: { xs: id ? 'flex' : 'none', md: 'flex' },
          flexDirection: 'column',
          minWidth: 0,
        }}
      >
        {!current && (
          <Typography color="text.secondary" sx={{ m: 'auto' }}>
            Pick a conversation
          </Typography>
        )}
        {current && (
          <>
            <Stack direction="row" sx={{ alignItems: 'center', p: 1 }}>
              <IconButton
                aria-label="Back to conversations"
                onClick={() => navigate('/messages')}
                sx={{ display: { md: 'none' } }}
              >
                <ArrowBackIcon />
              </IconButton>
              <Box sx={{ flex: 1, px: 1, minWidth: 0 }}>
                <Typography variant="h6" noWrap>
                  {current.listing.title}
                </Typography>
                <Typography variant="caption" color="text.secondary" noWrap>
                  {current.buyer.id === ME
                    ? current.seller.displayName
                    : current.buyer.displayName}
                  {(() => {
                    const otherId =
                      current.buyer.id === ME
                        ? current.seller.id
                        : current.buyer.id
                    const label = repLabel(otherId)
                    return label ? ` · ${label}` : ''
                  })()}
                </Typography>
              </Box>
              <Button
                component={Link}
                to={`/listings/${current.listing.id}`}
                size="small"
              >
                View listing
              </Button>
            </Stack>
            <Divider />
            <Stack spacing={1} sx={{ p: 2, flex: 1, overflowY: 'auto' }}>
              {hasOlder && (
                <Button size="small" onClick={loadOlder}>
                  Load older messages
                </Button>
              )}
              {messages.map((m, i) => {
                const mine = m.senderId === ME
                return (
                  <Fragment key={m.id}>
                    {newChunk(messages[i - 1], m) && (
                      <Typography
                        variant="caption"
                        color="text.secondary"
                        sx={{ alignSelf: 'center', pt: 1 }}
                      >
                        {when(m.createdAt)}
                      </Typography>
                    )}
                    <Stack
                      direction="row"
                      spacing={0.5}
                      sx={{
                        alignItems: 'flex-end',
                        alignSelf: mine ? 'flex-end' : 'flex-start',
                        maxWidth: '70%',
                        color: 'text.secondary',
                      }}
                    >
                      <Typography
                        variant="body2"
                        title={when(m.createdAt)}
                        sx={{
                          px: 1.5,
                          py: 0.75,
                          borderRadius: 1,
                          bgcolor: mine ? 'primary.main' : 'action.hover',
                          color: mine ? 'primary.contrastText' : 'text.primary',
                          whiteSpace: 'pre-wrap',
                        }}
                      >
                        {m.body}
                      </Typography>
                      {mine && statusIcon(m)}
                    </Stack>
                  </Fragment>
                )
              })}
            </Stack>
            <Divider />
            {isDone ? (
              <Stack spacing={1} sx={{ p: 1.5, alignItems: 'center' }}>
                {myReview ? (
                  <Typography color="text.secondary" variant="body2">
                    You {myReview.thumbsUp ? 'liked' : 'disliked'} this
                    transaction.
                  </Typography>
                ) : (
                  <>
                    <Typography variant="body2" color="text.secondary">
                      This listing is sold. How was the transaction?
                    </Typography>
                    <Stack direction="row" spacing={1}>
                      <Button
                        variant="outlined"
                        color="success"
                        startIcon={<ThumbUpIcon />}
                        disabled={reviewBusy}
                        onClick={() => handleReview(true)}
                      >
                        Like
                      </Button>
                      <Button
                        variant="outlined"
                        color="error"
                        startIcon={<ThumbDownIcon />}
                        disabled={reviewBusy}
                        onClick={() => handleReview(false)}
                      >
                        Dislike
                      </Button>
                    </Stack>
                  </>
                )}
              </Stack>
            ) : (
              <Stack
                component="form"
                direction="row"
                spacing={1}
                sx={{ p: 1.5 }}
                onSubmit={(e) => {
                  e.preventDefault()
                  if (text) send(current.id)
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
            )}
          </>
        )}
      </Box>
    </Paper>
  )
}

function newChunk(before: Message | undefined, m: Message) {
  if (!before) return true
  const hour = 60 * 60 * 1000
  return Date.parse(m.createdAt) - Date.parse(before.createdAt) > hour
}

function when(createdAt: string) {
  const date = new Date(createdAt)
  const time = date.toLocaleTimeString('da-DK', {
    hour: '2-digit',
    minute: '2-digit',
  })
  const yesterday = new Date()
  yesterday.setDate(yesterday.getDate() - 1)
  if (date.toDateString() === new Date().toDateString()) return 'Today ' + time
  if (date.toDateString() === yesterday.toDateString()) {
    return 'Yesterday ' + time
  }
  return (
    date.toLocaleDateString('en-GB', { day: 'numeric', month: 'short' }) +
    ' ' +
    time
  )
}
