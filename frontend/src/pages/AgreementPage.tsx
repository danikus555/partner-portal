import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { config } from '../config'
import { Link, useParams } from 'react-router-dom'
import { api, describeError, downloadFile, unwrap, type Schemas } from '../api/client'
import { useSession } from '../auth/AuthContext'
import { formatDate, ErrorBox, Field, Section, StatusBadge } from '../components/ui'
import { AccessRequestTable } from './AccessRequestTable'
import { isValidNationalId } from '../validation'
import { DocumentsSection } from './DocumentsSection'

type ExternalSystem = Schemas['ExternalSystem']
const SYSTEMS: { value: ExternalSystem; label: string }[] = [
  { value: 'OIS', label: 'ÕIS' },
  { value: 'MOODLE', label: 'Moodle' },
  { value: 'OTHER', label: 'Other' },
]
const EMPTY_PERSON = {
  firstName: '', lastName: '', email: '', nationalIdCountry: 'EE', nationalId: '', lecturer: false, entitlements: '', validFrom: '', validUntil: '',
  extraAccess: false, systems: [] as ExternalSystem[], otherSystems: '', comment: '',
}

export function AgreementPage() {
  const { agreementId = '' } = useParams()
  const session = useSession()
  const [agreement, setAgreement] = useState<Schemas['Agreement']>()
  const [requests, setRequests] = useState<Schemas['AccessRequest'][]>([])
  const [partner, setPartner] = useState<Schemas['Partner']>()
  const [error, setError] = useState<string>()
  const [notice, setNotice] = useState<string>()
  const [newUntil, setNewUntil] = useState('')
  const [person, setPerson] = useState(EMPTY_PERSON)

  const load = useCallback(async () => {
    try {
      const path = { params: { path: { agreementId } } }
      const a = unwrap(await api.GET('/api/v1/agreements/{agreementId}', path))
      setAgreement(a)
      setNewUntil(a.validUntil)
      setRequests(unwrap(await api.GET('/api/v1/agreements/{agreementId}/access-requests', path)))
      setPartner(unwrap(await api.GET('/api/v1/partners/{partnerId}', { params: { path: { partnerId: a.partnerId } } })))
    } catch (e) {
      setError(describeError(e))
    }
  }, [agreementId])

  useEffect(() => {
    void load()
  }, [load])

  async function act(action: () => Promise<unknown>, message?: string) {
    setError(undefined)
    setNotice(undefined)
    try {
      await action()
      if (message) setNotice(message)
      await load()
    } catch (e) {
      setError(describeError(e))
    }
  }

  const path = { params: { path: { agreementId } } }
  const approve = () => act(async () => unwrap(await api.POST('/api/v1/agreements/{agreementId}/approve', path)), 'Agreement approved.')
  const extend = (e: FormEvent) => {
    e.preventDefault()
    void act(async () => unwrap(await api.PATCH('/api/v1/agreements/{agreementId}', {
      ...path, body: { validUntil: newUntil, expectedVersion: agreement?.version },
    })), 'Validity updated. Access that ended with the agreement follows the new date.')
  }
  const terminate = () => {
    const reason = window.prompt('Reason for terminating the agreement')
    if (reason) void act(async () => unwrap(await api.POST('/api/v1/agreements/{agreementId}/terminate', { ...path, body: { reason } })), 'Agreement terminated; its access is revoked.')
  }
  const prefill = (w: Schemas['ProposedWorker']) =>
    setPerson({ ...person, firstName: w.firstName, lastName: w.lastName, email: w.email, validFrom: w.validFrom, validUntil: w.validUntil })

  const nationalIdOk = isValidNationalId(person.nationalIdCountry, person.nationalId)

  const addPerson = (e: FormEvent) => {
    e.preventDefault()
    if (!nationalIdOk) {
      setError(person.nationalIdCountry === 'EE' ? 'The Estonian personal code is not valid.' : 'Enter the national identifier and its 2-letter country code.')
      return
    }
    if (person.extraAccess && person.systems.includes('OTHER') && !person.otherSystems.trim()) {
      setError('Name the other system.')
      return
    }
    void act(async () => {
      const created = unwrap(await api.POST('/api/v1/access-requests', {
        body: {
          agreementId,
          person: {
            firstName: person.firstName, lastName: person.lastName, email: person.email,
            nationalIdentifier: { country: person.nationalIdCountry, value: person.nationalId },
          },
          affiliations: person.lecturer ? ['PARTNER', 'LECTURER'] : ['PARTNER'],
          requestedEntitlements: person.entitlements.split(',').map((s) => s.trim().toUpperCase()).filter(Boolean),
          validFrom: person.validFrom,
          validUntil: person.validUntil,
          additionalAccess: person.extraAccess ? {
            systems: person.systems,
            otherSystems: person.systems.includes('OTHER') ? person.otherSystems.trim() : undefined,
            comment: person.comment.trim() || undefined,
          } : undefined,
        },
      }))
      setPerson(EMPTY_PERSON)
      setNotice(created.status === 'MANUAL_REVIEW'
        ? 'The person partly matches existing records. Resolve the identity before approval.'
        : 'Access request created; confirm it below when ready.')
    })
  }

  if (!agreement) return <ErrorBox message={error} />
  const isManager = session.hasRole('PARTNER_MANAGER')
  const open = agreement.status === 'APPROVED' || agreement.status === 'PENDING_APPROVAL'

  return (
    <>
      <Section title={`Agreement ${agreement.agreementNumber}`}
        actions={<>
          {agreement.status === 'PENDING_APPROVAL' && isManager && <button onClick={approve}>Approve</button>}
          {open && isManager && <button className="secondary" onClick={terminate}>Terminate</button>}
        </>}>
        <dl className="facts">
          <dt>Partner</dt><dd>{partner && <Link to={`/staff/partners/${partner.id}`}>{partner.organization.name}</Link>}</dd>
          <dt>Type</dt><dd>{agreement.agreementType}</dd>
          <dt>Valid</dt><dd>{agreement.validFrom} – {agreement.validUntil}</dd>
          <dt>Status</dt><dd><StatusBadge status={agreement.status} /></dd>
          <dt>{config.orgShortName} sponsor</dt><dd>{agreement.responsiblePersonId}</dd>
          <dt>Created</dt><dd>{agreement.createdBy}, {formatDate(agreement.createdAt)}</dd>
          {agreement.approvedBy && (<><dt>Approved</dt><dd>{agreement.approvedBy}, {formatDate(agreement.approvedAt)} (version {agreement.approvedVersion})</dd></>)}
          {agreement.documentReference && (<><dt>Document</dt><dd>{agreement.documentReference}</dd></>)}
          {agreement.terminationReason && (<><dt>Termination reason</dt><dd>{agreement.terminationReason}</dd></>)}
        </dl>
        {open && isManager && (
          <form className="inline-form" onSubmit={extend}>
            <Field label="Valid until"><input type="date" value={newUntil} onChange={(e) => setNewUntil(e.target.value)} /></Field>
            <button type="submit" className="secondary">Change validity</button>
          </form>
        )}
        {notice && <p className="notice">{notice}</p>}
        <ErrorBox message={error} />
      </Section>

      <DocumentsSection agreementId={agreementId} canUpload={isManager && open} onError={setError} download={downloadFile} />

      <Section title="People and access">
        <AccessRequestTable requests={requests} onChanged={load} onError={setError} />
        {isManager && agreement.status === 'PENDING_APPROVAL' && (
          <p className="muted">Approve the agreement above, then add the people (with their personal code) here.</p>
        )}
        {isManager && agreement.status === 'APPROVED' && (
          <>
            <h3>Add a person who does the work</h3>
            {partner && partner.proposedWorkers.length > 0 && (
              <p className="muted">Proposed by the partner:{' '}
                {partner.proposedWorkers.map((w) => (
                  <button key={w.id} type="button" className="link" onClick={() => prefill(w)}>{w.firstName} {w.lastName}</button>
                ))}
              </p>
            )}
            <p className="muted">The person works under this {agreement.agreementType.toLowerCase()} agreement.</p>
            <form className="inline-form" onSubmit={addPerson}>
              <Field label="First name"><input value={person.firstName} onChange={(e) => setPerson({ ...person, firstName: e.target.value })} /></Field>
              <Field label="Last name"><input value={person.lastName} onChange={(e) => setPerson({ ...person, lastName: e.target.value })} /></Field>
              <Field label="E-mail"><input type="email" value={person.email} onChange={(e) => setPerson({ ...person, email: e.target.value })} /></Field>
              <Field label="Country" hint="Country that issued the identifier">
                <input value={person.nationalIdCountry} maxLength={2} size={3} required autoComplete="off"
                  onChange={(e) => setPerson({ ...person, nationalIdCountry: e.target.value.trim().toUpperCase() })} />
              </Field>
              <Field label="Personal code" hint="Required. Stored encrypted; shown masked">
                <input value={person.nationalId} required autoComplete="off" aria-invalid={person.nationalId !== '' && !nationalIdOk}
                  onChange={(e) => setPerson({ ...person, nationalId: e.target.value.trim() })} />
              </Field>
              <Field label="From"><input type="date" value={person.validFrom} min={agreement.validFrom} max={agreement.validUntil} onChange={(e) => setPerson({ ...person, validFrom: e.target.value })} /></Field>
              <Field label="Until"><input type="date" value={person.validUntil} min={agreement.validFrom} max={agreement.validUntil} onChange={(e) => setPerson({ ...person, validUntil: e.target.value })} /></Field>
              <Field label="Entitlements" hint="Comma separated, e.g. APP-TEACHING-PORTAL">
                <input value={person.entitlements} onChange={(e) => setPerson({ ...person, entitlements: e.target.value })} />
              </Field>
              {agreement.agreementType === 'TEACHING' && (
                <label className="checkbox"><input type="checkbox" checked={person.lecturer} onChange={(e) => setPerson({ ...person, lecturer: e.target.checked })} /><span>Lecturer</span></label>
              )}
              <div className="full-width">
                <label className="checkbox">
                  <input type="checkbox" checked={person.extraAccess} onChange={(e) => setPerson({ ...person, extraAccess: e.target.checked })} />
                  <span>Add additional roles, rights or access to other systems</span>
                </label>
                {person.extraAccess && (
                  <fieldset className="extra-access">
                    <legend>Systems</legend>
                    {SYSTEMS.map((s) => (
                      <label key={s.value} className="checkbox inline">
                        <input type="checkbox" checked={person.systems.includes(s.value)} onChange={(e) => setPerson({
                          ...person,
                          systems: e.target.checked ? [...person.systems, s.value] : person.systems.filter((v) => v !== s.value),
                        })} />
                        <span>{s.label}</span>
                      </label>
                    ))}
                    {person.systems.includes('OTHER') && (
                      <Field label="Other system(s)">
                        <input value={person.otherSystems} maxLength={200} required onChange={(e) => setPerson({ ...person, otherSystems: e.target.value })} />
                      </Field>
                    )}
                    <Field label="What is needed (optional)" hint="Roles, rights or courses, in free text">
                      <textarea value={person.comment} maxLength={1000} rows={3} onChange={(e) => setPerson({ ...person, comment: e.target.value })} />
                    </Field>
                  </fieldset>
                )}
              </div>
              <button type="submit">Request access</button>
            </form>
          </>
        )}
      </Section>
    </>
  )
}
