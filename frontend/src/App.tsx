import type { ReactNode } from 'react'
import { config } from './config'
import { BrowserRouter, Link, NavLink, Navigate, Route, Routes } from 'react-router-dom'
import { useSession } from './auth/AuthContext'
import { ThemeSwitch } from './components/theme'
import { LanguageSwitch, t } from './i18n'
import { AgreementPage } from './pages/AgreementPage'
import { HomePage } from './pages/HomePage'
import { PartnerDetailPage } from './pages/PartnerDetailPage'
import { PartnersPage } from './pages/PartnersPage'
import { AccessRequestsPage, AuditPage, ProvisioningPage } from './pages/QueuesPages'
import { RegisterPage } from './pages/RegisterPage'
import { ReportsPage } from './pages/ReportsPage'

function RequireStaff({ children }: { children: ReactNode }) {
  const session = useSession()
  if (session.isLoading) return <p className="muted">{t('Loading…')}</p>
  if (!session.isAuthenticated) {
    return (
      <section className="card">
        <h2>{t('Sign in required')}</h2>
        <button onClick={session.signIn}>{t('Sign in with your {org} account')}</button>
      </section>
    )
  }
  if (!session.user || session.user.roles.length === 0) {
    return <section className="card"><h2>{t('No access')}</h2><p>{t('Your account has no partner portal role. Ask the {org} IT service desk.')}</p></section>
  }
  return <>{children}</>
}

/** OIDC redirect target: waits until the code exchange is done, then opens the staff area. */
function AuthCallback() {
  const session = useSession()
  if (session.isAuthenticated && !session.isLoading) return <Navigate to="/staff/partners" replace />
  return <p className="muted">{t('Signing in…')}</p>
}

function Header() {
  const session = useSession()
  return (
    <header className="topbar">
      <a href="#main" className="skip-link">{t('Skip to content')}</a>
      <Link to="/" className="brand" aria-label={t('{orgName} partner portal, home')}>
        {config.logoUrl && <img src={config.logoUrl} alt="" className={`logo logo-light${config.logoDarkUrl ? ' has-dark' : ''}`} />}
        {config.logoUrl && config.logoDarkUrl && <img src={config.logoDarkUrl} alt="" className="logo logo-dark has-dark" />}
        <span className="brand-title">{config.orgShortName && <span className="brand-org">{config.orgShortName}</span>}<span className="brand-name">{t('Partner portal')}</span></span>
      </Link>
      {session.isAuthenticated && session.user && (
        <nav>
          <NavLink to="/staff/partners">{t('Partners')}</NavLink>
          <NavLink to="/staff/access-requests">{t('Access requests')}</NavLink>
          <NavLink to="/staff/provisioning">{t('Accounts')}</NavLink>
          {(session.hasRole('AUDITOR') || session.hasRole('PARTNER_MANAGER')) && <NavLink to="/staff/reports">{t('Reports')}</NavLink>}
          {(session.hasRole('AUDITOR') || session.hasRole('PARTNER_MANAGER')) && <NavLink to="/staff/audit">{t('Audit')}</NavLink>}
        </nav>
      )}
      <div className="user">
        <LanguageSwitch />
        <ThemeSwitch />
        {session.isAuthenticated ? (
          <>
            <span title={session.user?.roles.join(', ')}>{session.user?.displayName ?? session.user?.userId}</span>
            <button className="secondary" onClick={session.signOut}>{t('Sign out')}</button>
          </>
        ) : (
          <button className="secondary" onClick={session.signIn}>{t('Staff sign in')}</button>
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
          <Route path="*" element={<p>{t('Page not found.')} <Link to="/">{t('Start')}</Link></p>} />
        </Routes>
      </main>
    </BrowserRouter>
  )
}
