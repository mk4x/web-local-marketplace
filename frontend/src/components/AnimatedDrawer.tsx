import { AnimatePresence, motion } from 'framer-motion'
import { Paper } from '@mui/material'
import type { ReactNode } from 'react'

type Props = {
  open: boolean
  onClose: () => void
  children: ReactNode
}

export default function AnimatedDrawer({ open, onClose, children }: Props) {
  return (
    <AnimatePresence>
      {open && (
        <>
          <motion.div
            aria-hidden="true"
            onClick={onClose}
            initial={{ opacity: 0 }}
            animate={{ opacity: 1 }}
            exit={{ opacity: 0 }}
            transition={{ duration: 0.12 }}
            style={{
              position: 'fixed',
              inset: 0,
              zIndex: 1299,
              background: 'rgba(0, 0, 0, 0.35)',
            }}
          />
          <Paper
            component={motion.div}
            role="dialog"
            aria-modal="true"
            elevation={16}
            initial={{ x: '100%' }}
            animate={{ x: 0 }}
            exit={{ x: '100%' }}
            transition={{ type: 'tween', duration: 0.22, ease: 'easeOut' }}
            onClick={(event) => event.stopPropagation()}
            sx={{
              position: 'fixed',
              top: 0,
              right: 0,
              bottom: 0,
              zIndex: 1300,
              width: { xs: '100vw', sm: 680 },
              overflowY: 'auto',
              borderRadius: 0,
              p: { xs: 2, sm: 3 },
            }}
          >
            {children}
          </Paper>
        </>
      )}
    </AnimatePresence>
  )
}
