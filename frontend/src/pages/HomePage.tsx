import { Link } from 'react-router-dom'
import { useSession } from '../auth/AuthContext'
import { Section } from '../components/ui'

export function HomePage() {
  const session = useSession()
  return (
    <div className="two-col">
      <Section title="For partner companies">
        <p>Companies that provide services or lecturers to Tallinn University can register here. TLÜ reviews the registration and sets up access for the named people for the agreed period.</p>
        <Link className="button" to="/register">Register your company</Link>
      </Section>
      <Section title="For TLÜ staff">
        <p>Register partners, record agreements, request and approve access for partner employees.</p>
        {session.isAuthenticated ? <Link className="button" to="/staff">Open the partner registry</Link>
          : <button onClick={session.signIn}>Sign in</button>}
      </Section>
    </div>
  )
}
