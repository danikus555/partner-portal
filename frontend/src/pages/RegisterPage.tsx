import { useState, type FormEvent } from 'react'
import { SUGGESTED_ROLES, type SuggestedRole } from '../roles'
import { Link } from 'react-router-dom'
import { api, describeError, unwrap, type Schemas } from '../api/client'
import { ErrorBox, Field, Section } from '../components/ui'
import { isValidEmail, isValidRegistryCode } from '../validation'
import { t } from '../i18n'
import { WorkTypeFields, type AgreementType } from '../components/WorkTypeFields'

type Worker = Schemas['ProposedWorkerInput']

const emptyWorker = (): Worker => ({ firstName: '', lastName: '', email: '', workDescription: '', validFrom: '', validUntil: '', suggestedRole: 'OTHER' })

/** Public self-registration of a partner company. Creates a PENDING partner that TLÜ reviews. */
export function RegisterPage() {
  const [company, setCompany] = useState({ registryCode: '', name: '' })
  const [contact, setContact] = useState({ firstName: '', lastName: '', email: '', phone: '' })
  const [tluContactEmail, setTluContactEmail] = useState('')
  const [work, setWork] = useState({ type: 'SERVICE' as AgreementType, description: '' })
  const [workers, setWorkers] = useState<Worker[]>([])
  const [privacy, setPrivacy] = useState(false)
  const [error, setError] = useState<string>()
  const [receipt, setReceipt] = useState<Schemas['RegistrationReceipt']>()
  const [busy, setBusy] = useState(false)

  function validate(): string | undefined {
    if (!isValidRegistryCode(company.registryCode)) return t('Registry code must be a number of up to 10 digits.')
    if (company.name.trim().length < 2) return t('Company name is required.')
    if (!contact.firstName.trim() || !contact.lastName.trim()) return t('Contact person name is required.')
    if (!isValidEmail(contact.email)) return t('Contact e-mail is not valid.')
    if (work.description.trim().length < 3) return t('Describe the work you do for {org}.')
    if (tluContactEmail && !isValidEmail(tluContactEmail)) return t('{org} contact e-mail is not valid.')
    for (const w of workers) {
      if (!w.firstName || !w.lastName || !isValidEmail(w.email) || !w.validFrom || !w.validUntil) return t('Fill in all fields for each worker.')
      if (w.validUntil < w.validFrom) return t('A worker end date is before the start date.')
    }
    if (!privacy) return t('Please accept the privacy notice.')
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
        agreementType: work.type,
        workDescription: work.description.trim(),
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
      <Section title={t('Registration received')}>
        <p>{receipt.message}</p>
        <p>
          {t('Reference:')}{' '}<code>{receipt.referenceId}</code>
        </p>
        <Link to="/">{t('Back to start')}</Link>
      </Section>
    )
  }

  const updateWorker = (i: number, patch: Partial<Worker>) => setWorkers(workers.map((w, j) => (i === j ? { ...w, ...patch } : w)))

  return (
    <form onSubmit={submit} noValidate>
      <Section title={t('Register your company as a {org} partner')}>
        <p className="muted">{t('{org} reviews every registration. We only ask for the data needed to manage your access to {org} systems.')}</p>
        <div className="grid">
          <Field label={t('Registry code')} hint={t('Registrikood, digits only (up to 10)')}>
            <input value={company.registryCode} inputMode="numeric" maxLength={10} required
              onChange={(e) => setCompany({ ...company, registryCode: e.target.value.trim() })} />
          </Field>
          <Field label={t('Company name')}>
            <input value={company.name} maxLength={200} required onChange={(e) => setCompany({ ...company, name: e.target.value })} />
          </Field>
        </div>
        <h3>{t('What you do for {org}')}</h3>
        <div className="grid">
          <WorkTypeFields type={work.type} description={work.description}
            onChange={(type, description) => setWork({ type, description })} />
        </div>
        <h3>{t('Contact person')}</h3>
        <div className="grid">
          <Field label={t('First name')}><input value={contact.firstName} maxLength={100} onChange={(e) => setContact({ ...contact, firstName: e.target.value })} /></Field>
          <Field label={t('Last name')}><input value={contact.lastName} maxLength={100} onChange={(e) => setContact({ ...contact, lastName: e.target.value })} /></Field>
          <Field label={t('Work e-mail')}><input type="email" value={contact.email} maxLength={254} onChange={(e) => setContact({ ...contact, email: e.target.value })} /></Field>
          <Field label={t('Phone (optional)')}><input value={contact.phone} maxLength={30} onChange={(e) => setContact({ ...contact, phone: e.target.value })} /></Field>
        </div>
        <Field label={t('Your contact at {org} (optional)')} hint={t('E-mail of the {org} employee you work with')}>
          <input type="email" value={tluContactEmail} maxLength={254} onChange={(e) => setTluContactEmail(e.target.value)} />
        </Field>
      </Section>

      <Section title={t('People who will work at {org} (optional)')}
        actions={<button type="button" className="secondary" onClick={() => setWorkers([...workers, emptyWorker()])} disabled={workers.length >= 50}>{t('Add person')}</button>}>
        {workers.length === 0 && <p className="muted">{t('You can also leave this to {org}.')}</p>}
        {workers.map((w, i) => (
          <fieldset key={i} className="worker">
            <legend>Person {i + 1}</legend>
            <div className="grid">
              <Field label={t('First name')}><input value={w.firstName} maxLength={100} onChange={(e) => updateWorker(i, { firstName: e.target.value })} /></Field>
              <Field label={t('Last name')}><input value={w.lastName} maxLength={100} onChange={(e) => updateWorker(i, { lastName: e.target.value })} /></Field>
              <Field label={t('Work e-mail')}><input type="email" value={w.email} maxLength={254} onChange={(e) => updateWorker(i, { email: e.target.value })} /></Field>
              <Field label={t('Role')}>
                <select value={w.suggestedRole ?? 'OTHER'} onChange={(e) => updateWorker(i, { suggestedRole: e.target.value as SuggestedRole })}>
                  {SUGGESTED_ROLES.map((r) => <option key={r.value} value={r.value}>{t(r.label)}</option>)}
                </select>
              </Field>
              <Field label={t('Work description')}><input value={w.workDescription ?? ''} maxLength={500} placeholder={w.suggestedRole === 'LECTURER' ? t('Course(s) taught') : w.suggestedRole === 'DEVELOPER' ? t('System and access needed') : ''} onChange={(e) => updateWorker(i, { workDescription: e.target.value })} /></Field>
              <Field label={t('From')}><input type="date" value={w.validFrom} onChange={(e) => updateWorker(i, { validFrom: e.target.value })} /></Field>
              <Field label={t('Until')}><input type="date" value={w.validUntil} onChange={(e) => updateWorker(i, { validUntil: e.target.value })} /></Field>
            </div>
            <button type="button" className="link" onClick={() => setWorkers(workers.filter((_, j) => j !== i))}>{t('Remove')}</button>
          </fieldset>
        ))}
      </Section>

      <Section title={t('Privacy')}>
        <label className="checkbox">
          <input type="checkbox" checked={privacy} onChange={(e) => setPrivacy(e.target.checked)} />
          <span>
            {t('I have read the privacy notice. {org} processes the names and work contact details above only to manage partner access, and deletes or anonymises them after the retention period.')}
          </span>
        </label>
        <ErrorBox message={error} />
        <button type="submit" disabled={busy}>{busy ? t('Sending…') : t('Submit registration')}</button>
      </Section>
    </form>
  )
}
