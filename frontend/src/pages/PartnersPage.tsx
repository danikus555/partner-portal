import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { api, describeError, unwrap, type Schemas } from '../api/client'
import { useSession } from '../auth/AuthContext'
import { ErrorBox, Field, Section, StatusBadge } from '../components/ui'
import { isValidRegistryCode } from '../validation'
import { t } from '../i18n'
import { WorkTypeFields } from '../components/WorkTypeFields'

export function PartnersPage() {
  const session = useSession()
  const navigate = useNavigate()
  const [q, setQ] = useState('')
  const [status, setStatus] = useState<Schemas['PartnerStatus'] | ''>('')
  const [page, setPage] = useState<Schemas['PartnerPage']>()
  const [error, setError] = useState<string>()
  const [form, setForm] = useState({ registryCode: '', name: '', tluOwnerId: session.user?.userId ?? '', agreementType: 'SERVICE' as Schemas['AgreementType'], workDescription: '' })
  const [notice, setNotice] = useState<string>()

  const load = useCallback(async () => {
    try {
      setPage(unwrap(await api.GET('/api/v1/partners', { params: { query: { q: q || undefined, status: status || undefined, size: 50 } } })))
    } catch (e) {
      setError(describeError(e))
    }
  }, [q, status])

  useEffect(() => {
    void load()
  }, [load])

  async function register(e: FormEvent) {
    e.preventDefault()
    if (!isValidRegistryCode(form.registryCode)) return setError(t('Registry code must be a number of up to 10 digits.'))
    try {
      const result = await api.POST('/api/v1/partners', {
        body: { organization: { type: 'LEGAL_ENTITY', registryCode: form.registryCode, name: form.name }, tluOwnerId: form.tluOwnerId,
          agreementType: form.agreementType, workDescription: form.workDescription.trim() || undefined },
      })
      const partner = unwrap(result)
      if (result.response.status === 200) setNotice(`${partner.organization.name} is already registered; opening it.`)
      navigate(`/staff/partners/${partner.id}`)
    } catch (err) {
      setError(describeError(err))
    }
  }

  return (
    <>
      {session.hasRole('PARTNER_MANAGER') && (
        <Section title={t('Register a partner company')}>
          <form className="inline-form" onSubmit={register}>
            <Field label={t('Registry code')}><input value={form.registryCode} inputMode="numeric" maxLength={10} onChange={(e) => setForm({ ...form, registryCode: e.target.value.trim() })} /></Field>
            <Field label={t('Company name')}><input value={form.name} maxLength={200} onChange={(e) => setForm({ ...form, name: e.target.value })} /></Field>
            <WorkTypeFields type={form.agreementType} description={form.workDescription}
              onChange={(agreementType, workDescription) => setForm({ ...form, agreementType, workDescription })} />
            <Field label={t('{org} owner id')}><input value={form.tluOwnerId} maxLength={64} onChange={(e) => setForm({ ...form, tluOwnerId: e.target.value })} /></Field>
            <button type="submit">{t('Register')}</button>
          </form>
        </Section>
      )}
      <Section title={t('Partners')}>
        <div className="inline-form">
          <Field label={t('Search')}><input value={q} placeholder={t('Name or registry code')} onChange={(e) => setQ(e.target.value)} /></Field>
          <Field label={t('Status')}>
            <select value={status} onChange={(e) => setStatus(e.target.value as Schemas['PartnerStatus'] | '')}>
              <option value="">{t('All')}</option>
              <option value="PENDING_APPROVAL">{t('Pending approval')}</option>
              <option value="ACTIVE">{t('Active')}</option>
              <option value="REJECTED">{t('Rejected')}</option>
            </select>
          </Field>
        </div>
        {notice && <p className="muted">{notice}</p>}
        <ErrorBox message={error} />
        <table>
          <thead><tr><th>{t('Company')}</th><th>{t('Registry code')}</th><th>{t('Source')}</th><th>{t('Status')}</th></tr></thead>
          <tbody>
            {page?.items.map((p) => (
              <tr key={p.id}>
                <td><Link to={`/staff/partners/${p.id}`}>{p.organization.name}</Link></td>
                <td>{p.organization.registryCode}</td>
                <td>{p.source === 'SELF_REGISTRATION' ? t('Self-registered') : t('{org} staff')}</td>
                <td><StatusBadge status={p.status} /></td>
              </tr>
            ))}
            {page?.items.length === 0 && <tr><td colSpan={4} className="muted">{t('No partners found.')}</td></tr>}
          </tbody>
        </table>
      </Section>
    </>
  )
}
