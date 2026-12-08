import { useState, type FormEvent } from 'react'
import { SUGGESTED_ROLES, type SuggestedRole } from '../roles'
import { config } from '../config'
import { Link } from 'react-router-dom'
import { api, describeError, unwrap, type Schemas } from '../api/client'
import { ErrorBox, Field, Section } from '../components/ui'
import { isValidEmail, isValidRegistryCode } from '../validation'

type Worker = Schemas['ProposedWorkerInput']

const emptyWorker = (): Worker => ({ firstName: '', lastName: '', email: '', workDescription: '', validFrom: '', validUntil: '', suggestedRole: 'OTHER' })

/** Public self-registration of a partner company. Creates a PENDING partner that TLÜ reviews. */
export function RegisterPage() {
  const [company, setCompany] = useState({ registryCode: '', name: '' })
  const [contact, setContact] = useState({ firstName: '', lastName: '', email: '', phone: '' })
  const [tluContactEmail, setTluContactEmail] = useState('')
  const [workers, setWorkers] = useState<Worker[]>([])
  const [privacy, setPrivacy] = useState(false)
  const [error, setError] = useState<string>()
  const [receipt, setReceipt] = useState<Schemas['RegistrationReceipt']>()
  const [busy, setBusy] = useState(false)

  function validate(): string | undefined {
    if (!isValidRegistryCode(company.registryCode)) return 'Registry code must be a number of up to 10 digits.'
    if (company.name.trim().length < 2) return 'Company name is required.'
    if (!contact.firstName.trim() || !contact.lastName.trim()) return 'Contact person name is required.'
    if (!isValidEmail(contact.email)) return 'Contact e-mail is not valid.'
    if (tluContactEmail && !isValidEmail(tluContactEmail)) return `${config.orgShortName} contact e-mail is not valid.`
    for (const w of workers) {
      if (!w.firstName || !w.lastName || !isValidEmail(w.email) || !w.validFrom || !w.validUntil) return 'Fill in all fields for each worker.'
      if (w.validUntil < w.validFrom) return 'A worker end date is before the start date.'
    }
    if (!privacy) return 'Please accept the privacy notice.'
    return undefined
  }

  async function submit(e: FormEvent) {
    e.preventDefault()
    const problem = validate()
    setError(problem)
    if (problem) return
    setBusy(true)
    try {
      const body: Schemas['PartnerSelfRegistrationRequest'] = {
        organization: { type: 'LEGAL_ENTITY', registryCode: company.registryCode, name: company.name.trim() },
        contactPerson: { ...contact, phone: contact.phone || undefined },
        tluContactEmail: tluContactEmail || undefined,
        proposedWorkers: workers.map((w) => ({ ...w, workDescription: w.workDescription || undefined })),
        privacyNoticeAccepted: true,
      }
      setReceipt(unwrap(await api.POST('/api/v1/public/partner-registrations', { body })))
    } catch (err) {
      setError(describeError(err))
    } finally {
      setBusy(false)
    }
  }

  if (receipt) {
    return (
      <Section title="Registration received">
        <p>{receipt.message}</p>
        <p>
          Reference: <code>{receipt.referenceId}</code>
        </p>
        <Link to="/">Back to start</Link>
      </Section>
    )
  }

  const updateWorker = (i: number, patch: Partial<Worker>) => setWorkers(workers.map((w, j) => (i === j ? { ...w, ...patch } : w)))

  return (
    <form onSubmit={submit} noValidate>
      <Section title={`Register your company as a ${config.orgShortName} partner`}>
        <p className="muted">{config.orgShortName} reviews every registration. We only ask for the data needed to manage your access to {config.orgShortName} systems.</p>
        <div className="grid">
          <Field label="Registry code" hint="Registrikood, digits only (up to 10)">
            <input value={company.registryCode} inputMode="numeric" maxLength={10} required
              onChange={(e) => setCompany({ ...company, registryCode: e.target.value.trim() })} />
          </Field>
          <Field label="Company name">
            <input value={company.name} maxLength={200} required onChange={(e) => setCompany({ ...company, name: e.target.value })} />
          </Field>
        </div>
        <h3>Contact person</h3>
        <div className="grid">
          <Field label="First name"><input value={contact.firstName} maxLength={100} onChange={(e) => setContact({ ...contact, firstName: e.target.value })} /></Field>
          <Field label="Last name"><input value={contact.lastName} maxLength={100} onChange={(e) => setContact({ ...contact, lastName: e.target.value })} /></Field>
          <Field label="Work e-mail"><input type="email" value={contact.email} maxLength={254} onChange={(e) => setContact({ ...contact, email: e.target.value })} /></Field>
          <Field label="Phone (optional)"><input value={contact.phone} maxLength={30} onChange={(e) => setContact({ ...contact, phone: e.target.value })} /></Field>
        </div>
        <Field label={`Your contact at ${config.orgShortName} (optional)`} hint={`E-mail of the ${config.orgShortName} employee you work with`}>
          <input type="email" value={tluContactEmail} maxLength={254} onChange={(e) => setTluContactEmail(e.target.value)} />
        </Field>
      </Section>

      <Section title={`People who will work at ${config.orgShortName} (optional)`}
        actions={<button type="button" className="secondary" onClick={() => setWorkers([...workers, emptyWorker()])} disabled={workers.length >= 50}>Add person</button>}>
        {workers.length === 0 && <p className="muted">You can also leave this to {config.orgShortName}.</p>}
        {workers.map((w, i) => (
          <fieldset key={i} className="worker">
            <legend>Person {i + 1}</legend>
            <div className="grid">
              <Field label="First name"><input value={w.firstName} maxLength={100} onChange={(e) => updateWorker(i, { firstName: e.target.value })} /></Field>
              <Field label="Last name"><input value={w.lastName} maxLength={100} onChange={(e) => updateWorker(i, { lastName: e.target.value })} /></Field>
              <Field label="Work e-mail"><input type="email" value={w.email} maxLength={254} onChange={(e) => updateWorker(i, { email: e.target.value })} /></Field>
              <Field label="Role">
                <select value={w.suggestedRole ?? 'OTHER'} onChange={(e) => updateWorker(i, { suggestedRole: e.target.value as SuggestedRole })}>
                  {SUGGESTED_ROLES.map((r) => <option key={r.value} value={r.value}>{r.label}</option>)}
                </select>
              </Field>
              <Field label="Work description"><input value={w.workDescription ?? ''} maxLength={500} placeholder={w.suggestedRole === 'LECTURER' ? 'Course(s) taught' : w.suggestedRole === 'DEVELOPER' ? 'System and access needed' : ''} onChange={(e) => updateWorker(i, { workDescription: e.target.value })} /></Field>
              <Field label="From"><input type="date" value={w.validFrom} onChange={(e) => updateWorker(i, { validFrom: e.target.value })} /></Field>
              <Field label="Until"><input type="date" value={w.validUntil} onChange={(e) => updateWorker(i, { validUntil: e.target.value })} /></Field>
            </div>
            <button type="button" className="link" onClick={() => setWorkers(workers.filter((_, j) => j !== i))}>Remove</button>
          </fieldset>
        ))}
      </Section>

      <Section title="Privacy">
        <label className="checkbox">
          <input type="checkbox" checked={privacy} onChange={(e) => setPrivacy(e.target.checked)} />
          <span>
            I have read the privacy notice. {config.orgShortName} processes the names and work contact details above only to manage partner
            access, and deletes or anonymises them after the retention period.
          </span>
        </label>
        <ErrorBox message={error} />
        <button type="submit" disabled={busy}>{busy ? 'Sending…' : 'Submit registration'}</button>
      </Section>
    </form>
  )
}
