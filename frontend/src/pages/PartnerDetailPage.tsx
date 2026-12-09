import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { Link, useNavigate, useParams } from 'react-router-dom'
import { api, describeError, unwrap, type Schemas } from '../api/client'
import { useSession } from '../auth/AuthContext'
import { ErrorBox, Field, Section, StatusBadge } from '../components/ui'
import { roleLabel } from '../roles'
import { t } from '../i18n'
import { WorkTypeFields, agreementTypeLabel } from '../components/WorkTypeFields'

const today = () => new Date().toISOString().slice(0, 10)

export function PartnerDetailPage() {
  const { partnerId = '' } = useParams()
  const session = useSession()
  const navigate = useNavigate()
  const [partner, setPartner] = useState<Schemas['Partner']>()
  const [agreements, setAgreements] = useState<Schemas['Agreement'][]>([])
  const [error, setError] = useState<string>()
  const [contact, setContact] = useState({ firstName: '', lastName: '', email: '', phone: '' })
  const [agreement, setAgreement] = useState({ agreementType: 'SERVICE' as Schemas['AgreementType'], description: '', validFrom: today(), validUntil: '' })

  const load = useCallback(async () => {
    try {
      const path = { params: { path: { partnerId } } }
      const p = unwrap(await api.GET('/api/v1/partners/{partnerId}', path))
      setPartner(p)
      // the type and work named at registration prefill the new agreement
      if (p.agreementType) setAgreement((a) => ({ ...a, agreementType: p.agreementType!, description: p.workDescription ?? '' }))
      setAgreements(unwrap(await api.GET('/api/v1/partners/{partnerId}/agreements', path)))
    } catch (e) {
      setError(describeError(e))
    }
  }, [partnerId])

  useEffect(() => {
    void load()
  }, [load])

  async function act<T>(action: () => Promise<T>): Promise<T | undefined> {
    setError(undefined)
    try {
      const result = await action()
      await load()
      return result
    } catch (e) {
      setError(describeError(e))
      return undefined
    }
  }

  const path = { params: { path: { partnerId } } }
  const approve = () => act(async () => unwrap(await api.POST('/api/v1/partners/{partnerId}/approve', path)))
  const reject = () => {
    const reason = window.prompt(t('Reason for rejection'))
    if (reason) void act(async () => unwrap(await api.POST('/api/v1/partners/{partnerId}/reject', { ...path, body: { reason } })))
  }
  const addContact = (e: FormEvent) => {
    e.preventDefault()
    void act(async () => {
      unwrap(await api.POST('/api/v1/partners/{partnerId}/contacts', { ...path, body: { ...contact, phone: contact.phone || undefined } }))
      setContact({ firstName: '', lastName: '', email: '', phone: '' })
    })
  }
  const addAgreement = (e: FormEvent) => {
    e.preventDefault()
    void act(async () =>
      unwrap(await api.POST('/api/v1/agreements', {
        body: { ...agreement, description: agreement.description.trim() || undefined, partnerId, sourceSystem: 'PARTNER_PORTAL' },
      })).id,
    ).then((id) => { if (id) navigate(`/staff/agreements/${id}`) })
  }

  if (!partner) return <ErrorBox message={error ?? undefined} />
  const isManager = session.hasRole('PARTNER_MANAGER')

  return (
    <>
      <Section title={partner.organization.name}
        actions={partner.status === 'PENDING_APPROVAL' && isManager && (<>
          <button onClick={approve}>{t('Approve')}</button>
          <button className="secondary" onClick={reject}>{t('Reject')}</button>
        </>)}>
        <dl className="facts">
          <dt>{t('Registry code')}</dt><dd>{partner.organization.registryCode}</dd>
          <dt>{t('Status')}</dt><dd><StatusBadge status={partner.status} /></dd>
          {partner.agreementType && (<><dt>{t('Agreement type')}</dt><dd>{agreementTypeLabel(partner.agreementType)}</dd></>)}
          {partner.workDescription && (<><dt>{t('Work')}</dt><dd>{partner.workDescription}</dd></>)}
          <dt>{t('Source')}</dt><dd>{partner.source === 'SELF_REGISTRATION' ? t('Self-registered') : t('{org} staff')}</dd>
          <dt>{t('{org} owner')}</dt><dd>{partner.tluOwnerId ?? partner.tluContactEmail ?? '—'}</dd>
          {partner.decisionReason && (<><dt>{t('Decision reason')}</dt><dd>{partner.decisionReason}</dd></>)}
        </dl>
        <ErrorBox message={error} />
      </Section>

      <Section title={t('Contact persons')}>
        <p className="muted">{t('Contact persons are for communication only and get no account. People who need an account are added, with their personal code, on an approved agreement.')}</p>
        <table>
          <thead><tr><th>{t('Name')}</th><th>{t('E-mail')}</th><th>{t('Phone')}</th></tr></thead>
          <tbody>{partner.contactPersons.map((c) => (<tr key={c.id}><td>{c.firstName} {c.lastName}</td><td>{c.email}</td><td>{c.phone}</td></tr>))}</tbody>
        </table>
        {isManager && partner.status !== 'REJECTED' && (
          <form className="inline-form" onSubmit={addContact}>
            <Field label={t('First name')}><input value={contact.firstName} onChange={(e) => setContact({ ...contact, firstName: e.target.value })} /></Field>
            <Field label={t('Last name')}><input value={contact.lastName} onChange={(e) => setContact({ ...contact, lastName: e.target.value })} /></Field>
            <Field label={t('E-mail')}><input type="email" value={contact.email} onChange={(e) => setContact({ ...contact, email: e.target.value })} /></Field>
            <Field label={t('Phone')}><input value={contact.phone} onChange={(e) => setContact({ ...contact, phone: e.target.value })} /></Field>
            <button type="submit" className="secondary">{t('Add contact')}</button>
          </form>
        )}
      </Section>

      {partner.proposedWorkers.length > 0 && (
        <Section title={t('People proposed by the partner')}>
          <p className="muted">{t('Create an access request for them under an approved agreement.')}</p>
          <table>
            <thead><tr><th>{t('Name')}</th><th>{t('E-mail')}</th><th>{t('Suggested role')}</th><th>{t('Work')}</th><th>{t('Period')}</th></tr></thead>
            <tbody>{partner.proposedWorkers.map((w) => (
              <tr key={w.id}><td>{w.firstName} {w.lastName}</td><td>{w.email}</td><td>{t(roleLabel(w.suggestedRole))}</td><td>{w.workDescription}</td><td>{w.validFrom} – {w.validUntil}</td></tr>
            ))}</tbody>
          </table>
        </Section>
      )}

      <Section title={t('Agreements')}>
        <table>
          <thead><tr><th>{t('Number')}</th><th>{t('Type')}</th><th>{t('Valid')}</th><th>{t('Status')}</th></tr></thead>
          <tbody>
            {agreements.map((a) => (
              <tr key={a.id}>
                <td><Link to={`/staff/agreements/${a.id}`}>{a.agreementNumber}</Link></td>
                <td>{agreementTypeLabel(a.agreementType)}</td><td>{a.validFrom} – {a.validUntil}</td><td><StatusBadge status={a.status} /></td>
              </tr>
            ))}
            {agreements.length === 0 && <tr><td colSpan={4} className="muted">{t('No agreements yet.')}</td></tr>}
          </tbody>
        </table>
        {isManager && partner.status === 'PENDING_APPROVAL' && (
          <p className="muted">{t('Approve the partner above, then add agreements here.')}</p>
        )}
        {isManager && partner.status === 'ACTIVE' && (
          <form className="inline-form" onSubmit={addAgreement}>
            <WorkTypeFields type={agreement.agreementType} description={agreement.description}
              onChange={(agreementType, description) => setAgreement({ ...agreement, agreementType, description })} />
            <Field label={t('From')}><input type="date" value={agreement.validFrom} onChange={(e) => setAgreement({ ...agreement, validFrom: e.target.value })} /></Field>
            <Field label={t('Until')}><input type="date" value={agreement.validUntil} required onChange={(e) => setAgreement({ ...agreement, validUntil: e.target.value })} /></Field>
            <button type="submit">{t('Add agreement')}</button>
            <p className="muted full-width">{t('The agreement opens next: add the signed document and its number there.')}</p>
          </form>
        )}
      </Section>
    </>
  )
}
