import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { App } from './App'
import { PortalAuthProvider } from './auth/AuthContext'
import { applyTheme, storedTheme } from './components/theme'
import { I18nProvider } from './i18n'
import './styles.css'

applyTheme(storedTheme())

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <PortalAuthProvider>
      <I18nProvider>
        <App />
      </I18nProvider>
    </PortalAuthProvider>
  </StrictMode>,
)
