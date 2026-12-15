import {
  Fragment,
  useEffect,
  useMemo,
  useLayoutEffect,
  useRef,
  useState,
} from 'react'
import { Link, useNavigate, useParams } from 'react-router'
import {
  Avatar,
  Box,
  Button,
  CircularProgress,
  Collapse,
  Divider,
  Fade,
  IconButton,
  List,
  ListItemAvatar,
  ListItemButton,
  ListItemText,
  Paper,
  Skeleton,
  Stack,
  TextField,
  Typography,
} from '@mui/material'
import ArrowBackIcon from '@mui/icons-material/ArrowBack'
import ThumbUpIcon from '@mui/icons-material/ThumbUp'
import ThumbDownIcon from '@mui/icons-material/ThumbDown'
import ImageOutlinedIcon from '@mui/icons-material/ImageOutlined'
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
import { useQueries, useQueryClient } from '@tanstack/react-query'
import { useCurrentUser } from '../hooks/useMarketplaceQueries'
import UserReference from '../components/UserReference'

type PendingMessage = Message & {
  pending: true
  showSending: boolean
}

export default function MessagesPage() {
  const { id } = useParams()
  const navigate = useNavigate()
  const qc = useQueryClient()
  const [conversations, setConversations] = useState<Conversation[]>([])
  const [loadingConversations, setLoadingConversations] = useState(false)
  const [messages, setMessages] = useState<Message[]>([])
  const [loadingMessages, setLoadingMessages] = useState(false)
  const [pendingMessages, setPendingMessages] = useState<PendingMessage[]>([])
  const [text, setText] = useState('')
  const [reviewBusy, setReviewBusy] = useState(false)
  const [selectedMessageId, setSelectedMessageId] = useState<string | null>(
    null,
  )
  const messagesContainerRef = useRef<HTMLDivElement>(null)
  const initialScrollConversationRef = useRef<string | null>(null)
  const scrollAfterMessageRef = useRef(false)
  const preserveScrollRef = useRef<{
    height: number
    top: number
  } | null>(null)
  const { data: user } = useCurrentUser()
  const ME = user?.id ?? ''
  const current = conversations.find((c) => c.id === id)
  const displayMessages = [...messages, ...pendingMessages]

  useEffect(() => {
    if (!ME) return
    let active = true
    let requestInFlight = false
    let retryTimer: number | undefined

    function loadConversations() {
      if (requestInFlight) return
      requestInFlight = true
      setLoadingConversations(true)
      getConversations(ME)
        .then((next) => {
          if (!active) return
          setConversations(next)
          setLoadingConversations(false)
          if (retryTimer) window.clearTimeout(retryTimer)
          window.removeEventListener('online', loadConversations)
        })
        .catch(() => {
          // Keep the skeleton visible until data can be loaded.
          if (active && navigator.onLine) {
            retryTimer = window.setTimeout(loadConversations, 1000)
          }
        })
        .finally(() => {
          requestInFlight = false
        })
    }

    window.addEventListener('online', loadConversations)
    loadConversations()
    return () => {
      active = false
      if (retryTimer) window.clearTimeout(retryTimer)
      window.removeEventListener('online', loadConversations)
    }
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
    const conversationId = id
    initialScrollConversationRef.current = id
    setMessages([])
    setPendingMessages([])
    setLoadingMessages(true)
    let active = true
    let requestInFlight = false
    let retryTimer: number | undefined

    function loadMessages() {
      if (requestInFlight) return
      requestInFlight = true
      getMessages(conversationId)
        .then((page) => {
          if (!active) return
          setMessages(page)
          setHasOlder(page.length === MESSAGE_PAGE)
          setLoadingMessages(false)
          if (retryTimer) window.clearTimeout(retryTimer)
          window.removeEventListener('online', loadMessages)
        })
        .catch(() => {
          // Keep the skeleton visible until data can be loaded.
          if (active && navigator.onLine) {
            retryTimer = window.setTimeout(loadMessages, 1000)
          }
        })
        .finally(() => {
          requestInFlight = false
        })
    }

    window.addEventListener('online', loadMessages)
    loadMessages()
    void markRead(conversationId).catch(() => {})
    return () => {
      active = false
      if (retryTimer) window.clearTimeout(retryTimer)
      window.removeEventListener('online', loadMessages)
    }
  }, [id])

  useLayoutEffect(() => {
    if (!id || displayMessages.length === 0) return
    const messagesContainer = messagesContainerRef.current
    if (!messagesContainer) return

    if (preserveScrollRef.current) {
      const previous = preserveScrollRef.current
      messagesContainer.scrollTop =
        previous.top + messagesContainer.scrollHeight - previous.height
      preserveScrollRef.current = null
      return
    }

    if (initialScrollConversationRef.current === id) {
      messagesContainer.scrollTop = messagesContainer.scrollHeight
      initialScrollConversationRef.current = null
      return
    }

    if (scrollAfterMessageRef.current) {
      messagesContainer.scrollTo({
        top: messagesContainer.scrollHeight,
        behavior: 'smooth',
      })
      scrollAfterMessageRef.current = false
    }
  }, [current?.id, displayMessages.length, id])

  async function loadOlder() {
    const oldest = messages[0]
    if (!id || !oldest) return
    const messagesContainer = messagesContainerRef.current
    if (messagesContainer) {
      preserveScrollRef.current = {
        height: messagesContainer.scrollHeight,
        top: messagesContainer.scrollTop,
      }
    }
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
      // Outgoing messages are added by send() when the mutation resolves.
      // Ignoring their subscription event prevents the pending bubble and
      // the delivered message from being rendered at the same time.
      if (m.senderId === ME) return
      setMessages((old) => (old.some((o) => o.id === m.id) ? old : [...old, m]))
      markRead(id)
    })
  }, [id, ME, current?.listing.status])

  useEffect(() => {
    if (!ME) return
    return subscribeReads(ME, () => getConversations(ME).then(setConversations))
  }, [ME])

  useEffect(() => {
    function clearSelectedMessage(event: PointerEvent) {
      if (
        event.target instanceof Element &&
        event.target.closest('[data-message-bubble]')
      ) {
        return
      }
      setSelectedMessageId(null)
    }
    document.addEventListener('pointerdown', clearSelectedMessage)
    return () =>
      document.removeEventListener('pointerdown', clearSelectedMessage)
  }, [])

  const seenAt = current?.otherLastReadAt
  const recipient =
    current && (current.buyer.id === ME ? current.seller : current.buyer)
  const lastRecipientMessageIndex = displayMessages.reduce(
    (lastIndex, message, index) =>
      message.senderId !== ME ? index : lastIndex,
    -1,
  )
  const lastReadMessageIndex = seenAt
    ? displayMessages.reduce(
        (lastIndex, message, index) =>
          Date.parse(message.createdAt) <= Date.parse(seenAt)
            ? index
            : lastIndex,
        -1,
      )
    : -1
  const showRecipientReadReceipt =
    lastReadMessageIndex >= 0 &&
    lastReadMessageIndex > lastRecipientMessageIndex &&
    displayMessages[lastReadMessageIndex]?.senderId === ME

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

  function send(conversationId: string) {
    if (current?.listing.status === 'sold') return
    const temp: PendingMessage = {
      id: `pending-${Date.now()}-${Math.random().toString(36).slice(2)}`,
      senderId: ME,
      conversationId,
      body: text,
      createdAt: new Date().toISOString(),
      pending: true,
      showSending: false,
    }
    scrollAfterMessageRef.current = true
    setPendingMessages((old) => [...old, temp])
    setText('')
    const sendingTimer = window.setTimeout(() => {
      setPendingMessages((old) =>
        old.map((message) =>
          message.id === temp.id ? { ...message, showSending: true } : message,
        ),
      )
    }, 2000)
    let requestInFlight = false
    let delivered = false

    function attemptDelivery() {
      if (requestInFlight || delivered) return
      requestInFlight = true
      sendMessage(conversationId, ME, temp.body)
        .then((real) => {
          delivered = true
          window.clearTimeout(sendingTimer)
          window.removeEventListener('online', attemptDelivery)
          setPendingMessages((old) => old.filter((m) => m.id !== temp.id))
          if (id !== conversationId) return
          setMessages((old) =>
            old.some((message) => message.id === real.id)
              ? old
              : [...old, real],
          )
        })
        .catch(() => {
          // Keep the optimistic message pending while offline. It will be
          // retried when the browser reports that the connection is back.
          requestInFlight = false
        })
    }

    window.addEventListener('online', attemptDelivery)
    attemptDelivery()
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
          {loadingConversations && (
            <Stack spacing={1.5} sx={{ p: 2 }}>
              {Array.from({ length: 4 }, (_, index) => (
                <Stack key={index} direction="row" spacing={1.5}>
                  <Skeleton variant="circular" width={48} height={48} />
                  <Stack spacing={0.5} sx={{ flex: 1 }}>
                    <Skeleton variant="text" width="75%" />
                    <Skeleton variant="text" width="55%" />
                  </Stack>
                </Stack>
              ))}
            </Stack>
          )}
          {!loadingConversations && conversations.length === 0 && (
            <Typography color="text.secondary" sx={{ p: 2 }}>
              No messages yet
            </Typography>
          )}
          {sorted.map((c) => {
            const recipient = c.buyer.id === ME ? c.seller : c.buyer
            const label = repLabel(recipient.id)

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
                      {recipient.displayName}
                      {label ? ` · ${label}` : ''}
                      {c.lastMessage
                        ? ` · ${when(c.lastMessage.createdAt)}: ${c.lastMessage.body}`
                        : ' · No messages'}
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
          minHeight: 0,
        }}
      >
        {!current && loadingConversations && (
          <Stack spacing={2} sx={{ p: 2 }}>
            <Skeleton variant="rounded" height={56} />
            <Stack spacing={1} sx={{ flex: 1 }}>
              {Array.from({ length: 5 }, (_, index) => (
                <Skeleton
                  key={index}
                  variant="rounded"
                  height={36}
                  sx={{ alignSelf: index % 2 ? 'flex-end' : 'flex-start' }}
                  width={index % 2 ? '45%' : '60%'}
                />
              ))}
            </Stack>
          </Stack>
        )}
        {!current && !loadingConversations && (
          <Typography color="text.secondary" sx={{ m: 'auto' }}>
            Pick a conversation
          </Typography>
        )}
        {current && (
          <>
            <Stack
              direction="row"
              spacing={1}
              sx={{ alignItems: 'center', p: 1, minWidth: 0 }}
            >
              <IconButton
                aria-label="Back to conversations"
                onClick={() => navigate('/messages')}
                sx={{ display: { md: 'none' } }}
              >
                <ArrowBackIcon />
              </IconButton>
              <Stack sx={{ flex: 1, minWidth: 0 }}>
                <Stack
                  direction="row"
                  spacing={1}
                  sx={{
                    alignItems: 'center',
                    minWidth: 0,
                    width: 'fit-content',
                    maxWidth: '100%',
                    px: 0.5,
                    py: 0.25,
                    borderRadius: 2,
                    bgcolor: 'action.hover',
                  }}
                >
                  <Box
                    component={Link}
                    to={`/listings/${current.listing.id}`}
                    state={{ from: 'messages', conversationId: id }}
                    sx={{
                      minWidth: 0,
                      color: 'inherit',
                      textDecoration: 'none',
                      display: 'grid',
                      gridTemplateColumns: '32px minmax(0, 1fr)',
                      columnGap: 1,
                      alignSelf: 'flex-start',
                      width: 'fit-content',
                      maxWidth: '100%',
                      borderRadius: 1,
                      px: 1,
                      py: 0.5,
                      mx: -1,
                      my: -0.5,
                      '&:hover': {
                        bgcolor: 'action.hover',
                      },
                    }}
                  >
                    <Avatar
                      variant="rounded"
                      src={
                        current.listing.imageUrls?.[0]
                          ? `/images/${current.listing.imageUrls[0]}`
                          : undefined
                      }
                      alt={current.listing.title}
                      sx={{
                        width: 32,
                        height: 32,
                        borderRadius: 1.5,
                        gridRow: '1 / span 2',
                      }}
                    >
                      <ImageOutlinedIcon fontSize="small" />
                    </Avatar>
                    <Typography
                      variant="body2"
                      noWrap
                      sx={{ lineHeight: 1.2, minWidth: 0 }}
                    >
                      {current.listing.title}
                    </Typography>
                    <Typography
                      variant="caption"
                      color="text.secondary"
                      noWrap
                      sx={{ display: 'block', lineHeight: 1.2, mt: -0.25 }}
                    >
                      {listingSummary(
                        current.listing.kind,
                        current.listing.price,
                      )}
                    </Typography>
                  </Box>
                  {recipient && (
                    <UserReference
                      id={recipient.id}
                      displayName={recipient.displayName}
                      avatarUrl={recipient.avatarUrl}
                      size={32}
                    />
                  )}
                </Stack>
                {(() => {
                  const otherId =
                    current.buyer.id === ME
                      ? current.seller.id
                      : current.buyer.id
                  const label = repLabel(otherId)
                  return label ? (
                    <Typography variant="caption" color="text.secondary" noWrap>
                      {label}
                    </Typography>
                  ) : null
                })()}
              </Stack>
            </Stack>
            <Divider />
            <Stack
              ref={messagesContainerRef}
              spacing={1}
              sx={{ p: 2, flex: 1, minHeight: 0, overflowY: 'auto' }}
            >
              {loadingMessages &&
                Array.from({ length: 6 }, (_, index) => (
                  <Skeleton
                    key={index}
                    variant="rounded"
                    animation="wave"
                    height={36}
                    sx={{
                      alignSelf: index % 2 ? 'flex-end' : 'flex-start',
                    }}
                    width={index % 2 ? '45%' : '60%'}
                  />
                ))}
              {!loadingMessages && hasOlder && (
                <Button size="small" onClick={loadOlder}>
                  Load older messages
                </Button>
              )}
              {!loadingMessages &&
                displayMessages.map((m, i) => {
                  const mine = m.senderId === ME
                  const pendingMessage =
                    'pending' in m ? (m as PendingMessage) : null
                  const pending = !!pendingMessage
                  const sending = pendingMessage?.showSending ?? false
                  const selected = selectedMessageId === m.id
                  const seenByRecipient =
                    mine &&
                    !!seenAt &&
                    Date.parse(seenAt) >= Date.parse(m.createdAt)
                  const showReadReceipt =
                    showRecipientReadReceipt && i === lastReadMessageIndex
                  return (
                    <Fragment key={m.id}>
                      {newChunk(displayMessages[i - 1], m) && (
                        <Typography
                          variant="caption"
                          color="text.secondary"
                          sx={{ alignSelf: 'center', pt: 1 }}
                        >
                          {when(m.createdAt)}
                        </Typography>
                      )}
                      <Stack
                        sx={{
                          position: 'relative',
                          alignSelf: 'stretch',
                          width: '100%',
                        }}
                      >
                        <Fade
                          in={
                            selected &&
                            !pending &&
                            !newChunk(displayMessages[i - 1], m)
                          }
                          timeout={350}
                          unmountOnExit
                        >
                          <Typography
                            variant="caption"
                            color="text.secondary"
                            sx={{
                              position: 'absolute',
                              bottom: '100%',
                              left: '50%',
                              transform: 'translateX(-50%)',
                              opacity: 0.7,
                              whiteSpace: 'nowrap',
                            }}
                          >
                            {when(m.createdAt)}
                          </Typography>
                        </Fade>
                        <Box
                          data-message-bubble
                          onClick={() =>
                            setSelectedMessageId((selected) =>
                              selected === m.id ? null : m.id,
                            )
                          }
                          sx={{
                            alignSelf: mine ? 'flex-end' : 'flex-start',
                            maxWidth: '70%',
                            position: 'relative',
                            cursor: 'pointer',
                            transition:
                              'transform 350ms ease, box-shadow 350ms ease',
                            transform: selected ? 'translateY(-1px)' : 'none',
                            boxShadow: selected ? 1 : 0,
                          }}
                        >
                          <Typography
                            variant="body2"
                            sx={{
                              px: 1.5,
                              py: 0.75,
                              borderRadius: 1,
                              bgcolor: pending
                                ? 'primary.light'
                                : mine
                                  ? 'primary.main'
                                  : 'action.hover',
                              color: mine
                                ? 'primary.contrastText'
                                : 'text.primary',
                              whiteSpace: 'pre-wrap',
                            }}
                          >
                            {m.body}
                          </Typography>
                        </Box>
                        {sending && (
                          <Stack
                            direction="row"
                            spacing={0.5}
                            sx={{
                              alignSelf: 'flex-end',
                              alignItems: 'center',
                              color: 'text.secondary',
                              opacity: 0.7,
                            }}
                          >
                            <CircularProgress size={12} thickness={5} />
                            <Typography variant="caption">sending</Typography>
                          </Stack>
                        )}
                        {showReadReceipt ? (
                          <Stack
                            direction="row"
                            spacing={0.5}
                            sx={{
                              alignSelf: 'flex-end',
                              alignItems: 'center',
                              justifyContent: 'flex-end',
                              height: 20,
                              mt: 0.25,
                            }}
                          >
                            <Fade
                              in={selected && seenByRecipient}
                              timeout={350}
                              unmountOnExit
                            >
                              <Typography
                                variant="caption"
                                color="text.secondary"
                                sx={{ opacity: 0.7, whiteSpace: 'nowrap' }}
                              >
                                Seen {when(seenAt!)}
                              </Typography>
                            </Fade>
                            {showReadReceipt && recipient && (
                              <Avatar
                                src={avatarUrl(recipient.avatarUrl)}
                                alt={recipient.displayName}
                                sx={{ width: 20, height: 20, fontSize: 10 }}
                              />
                            )}
                          </Stack>
                        ) : (
                          <Collapse
                            in={selected && seenByRecipient}
                            timeout={350}
                            unmountOnExit
                          >
                            <Stack
                              direction="row"
                              sx={{
                                alignSelf: 'flex-end',
                                alignItems: 'center',
                                justifyContent: 'flex-end',
                                height: 20,
                                mt: 0.25,
                              }}
                            >
                              <Fade
                                in={selected && seenByRecipient}
                                timeout={350}
                                unmountOnExit
                              >
                                <Typography
                                  variant="caption"
                                  color="text.secondary"
                                  sx={{ opacity: 0.7, whiteSpace: 'nowrap' }}
                                >
                                  Seen {when(seenAt!)}
                                </Typography>
                              </Fade>
                            </Stack>
                          </Collapse>
                        )}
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
                  multiline
                  minRows={1}
                  maxRows={6}
                  placeholder="Write a message"
                  value={text}
                  onChange={(e) => setText(e.target.value)}
                  onKeyDown={(e) => {
                    if (
                      e.key === 'Enter' &&
                      !e.shiftKey &&
                      !e.nativeEvent.isComposing
                    ) {
                      e.preventDefault()
                      ;(e.target as HTMLTextAreaElement).form?.requestSubmit()
                    }
                  }}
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

function avatarUrl(url: string | null) {
  return url?.startsWith('http') ? url : url ? `/images/${url}` : undefined
}

function listingSummary(kind: string, price: string | null) {
  if (kind === 'free') return 'Free'
  if (kind === 'trade') return 'Trade'
  if (kind === 'wanted') {
    return price
      ? `Wanted · max price: ${price} kr`
      : 'Wanted · no maximum price'
  }
  return price ? `Sale · ${price} kr` : 'Sale · price on request'
}
