import { createContext, useContext, useEffect, useState, type ReactNode } from 'react'
import { AuthProvider, useAuth } from 'react-oidc-context'
import { WebStorageStateStore } from 'oidc-client-ts'
import { api, setTokenProvider, unwrap, type Schemas } from '../api/client'
import { config } from '../config'

type Role = Schemas['CurrentUser']['roles'][number]

interface Session {
  user?: Schemas['CurrentUser']
  isAuthenticated: boolean
  isLoading: boolean
  hasRole: (role: Role) => boolean
  signIn: () => void
  signOut: () => void
}

const SessionContext = createContext<Session | undefined>(undefined)

/** OIDC Authorization Code + PKCE against Keycloak now, Entra ID later (only config.js changes). */
export function PortalAuthProvider({ children }: { children: ReactNode }) {
  return (
    <AuthProvider
      authority={config.oidcAuthority}
      client_id={config.oidcClientId}
      scope={config.oidcScope}
      redirect_uri={`${window.location.origin}/auth/callback`}
      post_logout_redirect_uri={window.location.origin}
      userStore={new WebStorageStateStore({ store: window.sessionStorage })}
      onSigninCallback={() => window.history.replaceState({}, document.title, window.location.pathname)}
    >
      <SessionBridge>{children}</SessionBridge>
    </AuthProvider>
  )
}

function SessionBridge({ children }: { children: ReactNode }) {
  const auth = useAuth()
  const [user, setUser] = useState<Schemas['CurrentUser']>()
  const token = auth.user?.access_token

  setTokenProvider(() => token)

  useEffect(() => {
    if (!token) {
      setUser(undefined)
      return
    }
    api.GET('/api/v1/me').then(unwrap).then(setUser).catch(() => setUser(undefined))
  }, [token])

  const session: Session = {
    user,
    isAuthenticated: auth.isAuthenticated,
    isLoading: auth.isLoading || (auth.isAuthenticated && !user),
    hasRole: (role) => user?.roles.includes(role) ?? false,
    signIn: () => void auth.signinRedirect(),
    signOut: () => void auth.signoutRedirect(),
  }
  return <SessionContext.Provider value={session}>{children}</SessionContext.Provider>
}

export function useSession(): Session {
  const session = useContext(SessionContext)
  if (!session) throw new Error('useSession outside PortalAuthProvider')
  return session
}

export { SessionContext }
export type { Session, Role }
