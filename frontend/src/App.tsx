import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Navigate, Route, Routes } from 'react-router'
import { getCurrentUser } from './api/auth'
import Header from './components/Header'
import BrowsePage from './pages/BrowsePage'
import CreateListingPage from './pages/CreateListingPage'
import ListingPage from './pages/ListingPage'
import NotFoundPage from './pages/NotFoundPage'
import ProfilePage from './pages/ProfilePage'
import AuthPage from './pages/AuthPage'

function App() {
  // lives here so header can set it and browse page can read it
  const [search, setSearch] = useState('')
  const { data: user } = useQuery({
    queryKey: ['current-user'],
    queryFn: getCurrentUser,
  })

  return (
    <>
      <Header onSearch={setSearch} user={user ?? null} />
      <main className="p-6">
        <Routes>
          <Route path="/" element={<BrowsePage search={search} />} />
          <Route path="/listings/:id" element={<ListingPage />} />
          <Route
            path="/sell"
            element={<CreateListingPage user={user ?? null} />}
          />
          <Route path="/profile" element={<ProfilePage user={user} />} />
          <Route path="/login" element={<AuthPage />} />
          <Route path="/register" element={<AuthPage />} />
          <Route path="/auth" element={<Navigate to="/login" replace />} />
          <Route path="*" element={<NotFoundPage />} />
        </Routes>
      </main>
    </>
  )
}

export default App
