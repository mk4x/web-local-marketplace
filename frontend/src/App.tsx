import { useEffect, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Box, SpeedDial, SpeedDialIcon } from '@mui/material'
import { Navigate, Route, Routes, useLocation } from 'react-router'
import { getCurrentUser } from './api/auth'
import Header from './components/Header'
import BrowsePage from './pages/BrowsePage'
import MyListingsPage from './pages/MyListingsPage'
import ListingPage from './pages/ListingPage'
import NotFoundPage from './pages/NotFoundPage'
import ProfilePage from './pages/ProfilePage'
import AuthPage from './pages/AuthPage'
import MessagesPage from './pages/MessagesPage'
import CreateListingPage from './pages/CreateListingPage'

function App() {
  // lives here so header can set it and browse page can read it
  const location = useLocation()
  const search = new URLSearchParams(location.search).get('q') ?? ''
  const [createOpen, setCreateOpen] = useState(false)
  useEffect(() => {
    const title =
      location.pathname === '/'
        ? 'Browse Listings'
        : location.pathname === '/profile'
          ? 'Edit Profile'
          : location.pathname === '/login'
            ? 'Log In'
            : location.pathname === '/register'
              ? 'Register'
              : location.pathname.startsWith('/listings/')
                ? 'Listing Details'
                : location.pathname.startsWith('/users/')
                  ? 'User Profile'
                  : location.pathname.startsWith('/messages')
                    ? 'Messages'
                    : location.pathname.startsWith('/my-listings')
                      ? 'My Listings'
                      : 'Page not found'
    document.title = `${title} | Local Marketplace`
  }, [location.pathname])
  const { data: user } = useQuery({
    queryKey: ['current-user'],
    queryFn: getCurrentUser,
  })
  const hasAppPage =
    location.pathname === '/' ||
    location.pathname === '/my-listings' ||
    location.pathname === '/profile' ||
    location.pathname.startsWith('/listings/') ||
    location.pathname.startsWith('/users/')
  return (
    <>
      <Header user={user ?? null} />
      <Box component="main" sx={{ p: { xs: 2, md: 3 } }}>
        <Routes>
          <Route
            path="/"
            element={<BrowsePage search={search} user={user ?? null} />}
          />
          <Route path="/my-listings" element={<MyListingsPage />} />
          <Route path="/listings/:id" element={<ListingPage />} />
          <Route path="/messages" element={<MessagesPage />} />
          <Route path="/messages/:id" element={<MessagesPage />} />
          <Route path="/profile" element={<ProfilePage user={user} />} />
          <Route path="/users/:id" element={<ProfilePage user={user} />} />
          <Route path="/login" element={<AuthPage />} />
          <Route path="/register" element={<AuthPage />} />
          <Route path="/auth" element={<Navigate to="/login" replace />} />
          <Route path="*" element={<NotFoundPage />} />
        </Routes>
      </Box>
      {user && hasAppPage && (
        <>
          <SpeedDial
            ariaLabel="Create a listing"
            icon={
              <SpeedDialIcon
                sx={{
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'center',
                  width: 24,
                  lineHeight: 1,
                }}
              />
            }
            onClick={() => setCreateOpen(true)}
            sx={{ position: 'fixed', right: 24, bottom: 24 }}
          />
          <CreateListingPage
            user={user}
            open={createOpen}
            onClose={() => setCreateOpen(false)}
          />
        </>
      )}
    </>
  )
}

export default App
