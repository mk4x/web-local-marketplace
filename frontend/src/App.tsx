import { useEffect, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Box } from '@mui/material'
import { Navigate, Route, Routes, useLocation } from 'react-router'
import { getCurrentUser } from './api/auth'
import Header from './components/Header'
import BrowsePage from './pages/BrowsePage'
import ListingPage from './pages/ListingPage'
import NotFoundPage from './pages/NotFoundPage'
import ProfilePage from './pages/ProfilePage'
import AuthPage from './pages/AuthPage'
import ChatWidget from './components/ChatWidget.tsx'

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
                : 'Page Not Found'
    document.title = `${title} | Local Marketplace`
  }, [location.pathname])
  const { data: user } = useQuery({
    queryKey: ['current-user'],
    queryFn: getCurrentUser,
  })
  const [chatOpen, setChatOpen] = useState(false)

  return (
    <>
      <Header
        user={user ?? null}
        onMessages={() => setChatOpen((open) => !open)}
      />
      <Box component="main" sx={{ p: { xs: 2, md: 3 } }}>
        <Routes>
          <Route
            path="/"
            element={<BrowsePage search={search} user={user ?? null} />}
          />
          <Route path="/listings/:id" element={<ListingPage />} />
          <Route path="/profile" element={<ProfilePage user={user} />} />
          <Route path="/login" element={<AuthPage />} />
          <Route path="/register" element={<AuthPage />} />
          <Route path="/auth" element={<Navigate to="/login" replace />} />
          <Route path="*" element={<NotFoundPage />} />
        </Routes>
      </Box>
      <ChatWidget open={chatOpen} onClose={() => setChatOpen(false)} />
    </>
  )
}

export default App
