import { useEffect } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Box } from '@mui/material'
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

function App() {
  // lives here so header can set it and browse page can read it
  const location = useLocation()
  const search = new URLSearchParams(location.search).get('q') ?? ''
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
                    : location.pathname.startsWith('/mylistings')
                      ? 'My Listings'
                      : 'Page not found'
    document.title = `${title} | Local Marketplace`
  }, [location.pathname])
  const { data: user } = useQuery({
    queryKey: ['current-user'],
    queryFn: getCurrentUser,
  })
  return (
    <>
      <Header user={user ?? null} />
      <Box component="main" sx={{ p: { xs: 2, md: 3 } }}>
        <Routes>
          <Route
            path="/"
            element={<BrowsePage search={search} user={user ?? null} />}
          />
          <Route path="/mylistings" element={<MyListingsPage />} />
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
    </>
  )
}

export default App
