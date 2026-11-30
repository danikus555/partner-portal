import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { config } from './config'
import { App } from './App'
import { PortalAuthProvider } from './auth/AuthContext'
import './styles.css'

document.title = `${config.orgShortName} partner portal`

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <PortalAuthProvider>
      <App />
    </PortalAuthProvider>
  </StrictMode>,
)
