import type { ReactNode } from 'react'
import { config } from './config'
import { BrowserRouter, Link, NavLink, Navigate, Route, Routes } from 'react-router-dom'
import { useSession } from './auth/AuthContext'
import { ThemeSwitch } from './components/theme'
import { AgreementPage } from './pages/AgreementPage'
import { HomePage } from './pages/HomePage'
import { PartnerDetailPage } from './pages/PartnerDetailPage'
import { PartnersPage } from './pages/PartnersPage'
import { AccessRequestsPage, AuditPage, ProvisioningPage } from './pages/QueuesPages'
import { RegisterPage } from './pages/RegisterPage'
import { ReportsPage } from './pages/ReportsPage'

function RequireStaff({ children }: { children: ReactNode }) {
  const session = useSession()
  if (session.isLoading) return <p className="muted">Loading…</p>
  if (!session.isAuthenticated) {
    return (
      <section className="card">
        <h2>Sign in required</h2>
        <button onClick={session.signIn}>Sign in with your {config.orgShortName} account</button>
      </section>
    )
  }
  if (!session.user || session.user.roles.length === 0) {
    return <section className="card"><h2>No access</h2><p>Your account has no partner portal role. Ask the {config.orgShortName} IT service desk.</p></section>
  }
  return <>{children}</>
}

/** OIDC redirect target: waits until the code exchange is done, then opens the staff area. */
function AuthCallback() {
  const session = useSession()
  if (session.isAuthenticated && !session.isLoading) return <Navigate to="/staff/partners" replace />
  return <p className="muted">Signing in…</p>
}

function Header() {
  const session = useSession()
  return (
    <header className="topbar">
      <a href="#main" className="skip-link">Skip to content</a>
      <Link to="/" className="brand" aria-label={`${config.orgName} partner portal, home`}>
        {config.logoUrl && <img src={config.logoUrl} alt="" className="logo" />}
        <span className="brand-title"><span className="brand-org">{config.orgShortName}</span><span className="brand-name">Partner portal</span></span>
      </Link>
      {session.isAuthenticated && session.user && (
        <nav>
          <NavLink to="/staff/partners">Partners</NavLink>
          <NavLink to="/staff/access-requests">Access requests</NavLink>
          <NavLink to="/staff/provisioning">Accounts</NavLink>
          {(session.hasRole('AUDITOR') || session.hasRole('PARTNER_MANAGER')) && <NavLink to="/staff/reports">Reports</NavLink>}
          {(session.hasRole('AUDITOR') || session.hasRole('PARTNER_MANAGER')) && <NavLink to="/staff/audit">Audit</NavLink>}
        </nav>
      )}
      <div className="user">
        <ThemeSwitch />
        {session.isAuthenticated ? (
          <>
            <span title={session.user?.roles.join(', ')}>{session.user?.displayName ?? session.user?.userId}</span>
            <button className="secondary" onClick={session.signOut}>Sign out</button>
          </>
        ) : (
          <button className="secondary" onClick={session.signIn}>Staff sign in</button>
        )}
      </div>
    </header>
  )
}

export function App() {
  return (
    <BrowserRouter>
      <Header />
      <main id="main" tabIndex={-1}>
        <Routes>
          <Route path="/" element={<HomePage />} />
          <Route path="/register" element={<RegisterPage />} />
          <Route path="/auth/callback" element={<AuthCallback />} />
          <Route path="/staff" element={<Navigate to="/staff/partners" replace />} />
          <Route path="/staff/partners" element={<RequireStaff><PartnersPage /></RequireStaff>} />
          <Route path="/staff/partners/:partnerId" element={<RequireStaff><PartnerDetailPage /></RequireStaff>} />
          <Route path="/staff/agreements/:agreementId" element={<RequireStaff><AgreementPage /></RequireStaff>} />
          <Route path="/staff/access-requests" element={<RequireStaff><AccessRequestsPage /></RequireStaff>} />
          <Route path="/staff/provisioning" element={<RequireStaff><ProvisioningPage /></RequireStaff>} />
          <Route path="/staff/reports" element={<RequireStaff><ReportsPage /></RequireStaff>} />
          <Route path="/staff/audit" element={<RequireStaff><AuditPage /></RequireStaff>} />
          <Route path="*" element={<p>Page not found. <Link to="/">Start</Link></p>} />
        </Routes>
      </main>
    </BrowserRouter>
  )
}
