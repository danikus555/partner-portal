import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { config } from '../config'
import { Link, useParams } from 'react-router-dom'
import { api, describeError, unwrap, type Schemas } from '../api/client'
import { useSession } from '../auth/AuthContext'
import { ErrorBox, Field, Section, StatusBadge } from '../components/ui'

const today = () => new Date().toISOString().slice(0, 10)

export function PartnerDetailPage() {
  const { partnerId = '' } = useParams()
  const session = useSession()
  const [partner, setPartner] = useState<Schemas['Partner']>()
  const [agreements, setAgreements] = useState<Schemas['Agreement'][]>([])
  const [error, setError] = useState<string>()
  const [contact, setContact] = useState({ firstName: '', lastName: '', email: '', phone: '' })
  const [agreement, setAgreement] = useState({
    agreementNumber: '', agreementType: 'SERVICE' as Schemas['AgreementType'], validFrom: today(), validUntil: '',
    responsiblePersonId: session.user?.userId ?? '', documentReference: '',
  })

  const load = useCallback(async () => {
    try {
      const path = { params: { path: { partnerId } } }
      setPartner(unwrap(await api.GET('/api/v1/partners/{partnerId}', path)))
      setAgreements(unwrap(await api.GET('/api/v1/partners/{partnerId}/agreements', path)))
    } catch (e) {
      setError(describeError(e))
    }
  }, [partnerId])

  useEffect(() => {
    void load()
  }, [load])

  async function act(action: () => Promise<unknown>) {
    setError(undefined)
    try {
      await action()
      await load()
    } catch (e) {
      setError(describeError(e))
    }
  }

  const path = { params: { path: { partnerId } } }
  const approve = () => act(async () => unwrap(await api.POST('/api/v1/partners/{partnerId}/approve', path)))
  const reject = () => {
    const reason = window.prompt('Reason for rejection')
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
        body: { ...agreement, partnerId, sourceSystem: 'PARTNER_PORTAL', documentReference: agreement.documentReference || undefined },
      })),
    )
  }

  if (!partner) return <ErrorBox message={error ?? undefined} />
  const isManager = session.hasRole('PARTNER_MANAGER')
  const isApprover = session.hasRole('ACCESS_APPROVER')

  return (
    <>
      <Section title={partner.organization.name}
        actions={partner.status === 'PENDING_APPROVAL' && isApprover && (<>
          <button onClick={approve}>Approve</button>
          <button className="secondary" onClick={reject}>Reject</button>
        </>)}>
        <dl className="facts">
          <dt>Registry code</dt><dd>{partner.organization.registryCode}</dd>
          <dt>Status</dt><dd><StatusBadge status={partner.status} /></dd>
          <dt>Source</dt><dd>{partner.source === 'SELF_REGISTRATION' ? 'Self-registered' : `${config.orgShortName} staff`}</dd>
          <dt>{config.orgShortName} owner</dt><dd>{partner.tluOwnerId ?? partner.tluContactEmail ?? '—'}</dd>
          {partner.decisionReason && (<><dt>Decision reason</dt><dd>{partner.decisionReason}</dd></>)}
        </dl>
        <ErrorBox message={error} />
      </Section>

      <Section title="Contact persons">
        <p className="muted">Contact persons are for communication only and get no account. People who need an account are added, with their personal code, on an approved agreement.</p>
        <table>
          <thead><tr><th>Name</th><th>E-mail</th><th>Phone</th></tr></thead>
          <tbody>{partner.contactPersons.map((c) => (<tr key={c.id}><td>{c.firstName} {c.lastName}</td><td>{c.email}</td><td>{c.phone}</td></tr>))}</tbody>
        </table>
        {isManager && partner.status !== 'REJECTED' && (
          <form className="inline-form" onSubmit={addContact}>
            <Field label="First name"><input value={contact.firstName} onChange={(e) => setContact({ ...contact, firstName: e.target.value })} /></Field>
            <Field label="Last name"><input value={contact.lastName} onChange={(e) => setContact({ ...contact, lastName: e.target.value })} /></Field>
            <Field label="E-mail"><input type="email" value={contact.email} onChange={(e) => setContact({ ...contact, email: e.target.value })} /></Field>
            <Field label="Phone"><input value={contact.phone} onChange={(e) => setContact({ ...contact, phone: e.target.value })} /></Field>
            <button type="submit" className="secondary">Add contact</button>
          </form>
        )}
      </Section>

      {partner.proposedWorkers.length > 0 && (
        <Section title="People proposed by the partner">
          <p className="muted">Create an access request for them under an approved agreement.</p>
          <table>
            <thead><tr><th>Name</th><th>E-mail</th><th>Work</th><th>Period</th></tr></thead>
            <tbody>{partner.proposedWorkers.map((w) => (
              <tr key={w.id}><td>{w.firstName} {w.lastName}</td><td>{w.email}</td><td>{w.workDescription}</td><td>{w.validFrom} – {w.validUntil}</td></tr>
            ))}</tbody>
          </table>
        </Section>
      )}

      <Section title="Agreements">
        <table>
          <thead><tr><th>Number</th><th>Type</th><th>Valid</th><th>Status</th></tr></thead>
          <tbody>
            {agreements.map((a) => (
              <tr key={a.id}>
                <td><Link to={`/staff/agreements/${a.id}`}>{a.agreementNumber}</Link></td>
                <td>{a.agreementType}</td><td>{a.validFrom} – {a.validUntil}</td><td><StatusBadge status={a.status} /></td>
              </tr>
            ))}
            {agreements.length === 0 && <tr><td colSpan={4} className="muted">No agreements yet.</td></tr>}
          </tbody>
        </table>
        {isManager && partner.status === 'PENDING_APPROVAL' && (
          <p className="muted">Agreements can be added once the partner is approved.</p>
        )}
        {isManager && partner.status === 'ACTIVE' && (
          <form className="inline-form" onSubmit={addAgreement}>
            <Field label="Agreement number"><input value={agreement.agreementNumber} placeholder="WD-2026-145" onChange={(e) => setAgreement({ ...agreement, agreementNumber: e.target.value })} /></Field>
            <Field label="Type">
              <select value={agreement.agreementType} onChange={(e) => setAgreement({ ...agreement, agreementType: e.target.value as Schemas['AgreementType'] })}>
                <option value="SERVICE">Service</option><option value="TEACHING">Teaching</option>
                <option value="COOPERATION">Cooperation</option><option value="OTHER">Other</option>
              </select>
            </Field>
            <Field label="From"><input type="date" value={agreement.validFrom} onChange={(e) => setAgreement({ ...agreement, validFrom: e.target.value })} /></Field>
            <Field label="Until"><input type="date" value={agreement.validUntil} onChange={(e) => setAgreement({ ...agreement, validUntil: e.target.value })} /></Field>
            <Field label={`${config.orgShortName} sponsor id`}><input value={agreement.responsiblePersonId} onChange={(e) => setAgreement({ ...agreement, responsiblePersonId: e.target.value })} /></Field>
            <Field label="Document reference"><input value={agreement.documentReference} placeholder="WebDesktop link" onChange={(e) => setAgreement({ ...agreement, documentReference: e.target.value })} /></Field>
            <button type="submit">Add agreement</button>
          </form>
        )}
      </Section>
    </>
  )
}
