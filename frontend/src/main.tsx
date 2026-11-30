import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { App } from './App'
import { PortalAuthProvider } from './auth/AuthContext'
import './styles.css'

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <PortalAuthProvider>
      <App />
    </PortalAuthProvider>
  </StrictMode>,
)
