import tailwindcss from '@tailwindcss/vite'
import react from '@vitejs/plugin-react'
import { defineConfig, loadEnv } from 'vite'

// https://vite.dev/config/
export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, '..', '')
  const googleKey = env.GOOGLE_API_KEY || process.env.GOOGLE_API_KEY || ''

  return {
    envDir: '..',
    define: {
      'import.meta.env.GOOGLE_API_KEY': JSON.stringify(googleKey),
    },
    plugins: [react(), tailwindcss()],
    server: {
      proxy: {
        '/api': 'http://localhost:8080',
        '/auth': 'http://localhost:8080',
        '/graphql': { target: 'http://localhost:8080', ws: true },
        '/images': 'http://localhost:8080',
      },
    },
  }
})
