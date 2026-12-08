import { Link } from 'react-router-dom'
import { useSession } from '../auth/AuthContext'
import { Section } from '../components/ui'
import { t } from '../i18n'

export function HomePage() {
  const session = useSession()
  return (
    <div className="two-col">
      <Section title={t('For partner companies')}>
        <p>{t('Companies that provide services or lecturers to {orgName} can register here. {org} reviews the registration and sets up access for the named people for the agreed period.')}</p>
        <Link className="button" to="/register">{t('Register your company')}</Link>
      </Section>
      <Section title={t('For {org} staff')}>
        <p>{t('Register partners, record agreements, request and approve access for partner employees.')}</p>
        {session.isAuthenticated ? <Link className="button" to="/staff">{t('Open the partner registry')}</Link>
          : <button onClick={session.signIn}>{t('Sign in')}</button>}
      </Section>
    </div>
  )
}
