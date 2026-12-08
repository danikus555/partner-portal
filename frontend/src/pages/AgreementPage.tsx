import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { config } from '../config'
import { Link, useParams } from 'react-router-dom'
import { api, describeError, unwrap, type Schemas } from '../api/client'
import { useSession } from '../auth/AuthContext'
import { formatDate, ErrorBox, Field, Section, StatusBadge } from '../components/ui'
import { AccessRequestTable } from './AccessRequestTable'
import { isValidNationalId } from '../validation'
import { DocumentsSection } from './DocumentsSection'
import { presetFor, roleLabel, SYSTEMS, type ExternalSystem } from '../roles'

type Person = typeof BLANK & { role: boolean; extraAccess: boolean; systems: ExternalSystem[] }
const BLANK = {
  firstName: '', lastName: '', email: '', nationalIdCountry: 'EE', nationalId: '', entitlements: '', validFrom: '', validUntil: '',
  otherSystems: '', comment: '',
}
/** A new person starts with the role and systems that fit the agreement type. */
const emptyPerson = (type: Schemas['AgreementType']): Person => {
  const preset = presetFor(type)
  return { ...BLANK, role: !!preset.role, extraAccess: preset.extraAccess, systems: [...preset.systems] }
}

/** Someone the portal already knows for this partner: a contact person or a person the partner proposed. */
export interface KnownPerson { firstName: string; lastName: string; email: string; source: string; validFrom?: string; validUntil?: string; suggestedRole?: Schemas['SuggestedRole'] }

export function knownPeople(partner?: Schemas['Partner']): KnownPerson[] {
  if (!partner) return []
  const people: KnownPerson[] = [
    ...partner.proposedWorkers.map((w) => ({ ...w, source: w.suggestedRole ? `proposed as ${roleLabel(w.suggestedRole).toLowerCase()}` : 'proposed by the partner' })),
    ...partner.contactPersons.map((c) => ({ firstName: c.firstName, lastName: c.lastName, email: c.email, source: 'contact person' })),
  ]
  const seen = new Set<string>()
  return people.filter((p) => !seen.has(p.email.toLowerCase()) && !!seen.add(p.email.toLowerCase()))
}

/** People whose name or e-mail starts with what was typed (at least 2 letters). */
export function matchPeople(people: KnownPerson[], typed: { firstName: string; lastName: string; email: string }): KnownPerson[] {
  const terms = [typed.firstName, typed.lastName, typed.email].map((t) => t.trim().toLowerCase()).filter((t) => t.length >= 2)
  if (terms.length === 0) return []
  return people.filter((p) => {
    const words = [p.firstName, p.lastName, p.email, `${p.firstName} ${p.lastName}`].map((w) => w.toLowerCase())
    const already = p.firstName === typed.firstName && p.lastName === typed.lastName && p.email === typed.email
    return !already && terms.every((t) => words.some((w) => w.startsWith(t)))
  })
}

export function AgreementPage() {
  const { agreementId = '' } = useParams()
  const session = useSession()
  const [agreement, setAgreement] = useState<Schemas['Agreement']>()
  const [requests, setRequests] = useState<Schemas['AccessRequest'][]>([])
  const [partner, setPartner] = useState<Schemas['Partner']>()
  const [error, setError] = useState<string>()
  const [notice, setNotice] = useState<string>()
  const [changes, setChanges] = useState({ agreementNumber: '', documentReference: '', validUntil: '' })
  const [person, setPerson] = useState<Person>(emptyPerson('OTHER'))

  const load = useCallback(async () => {
    try {
      const path = { params: { path: { agreementId } } }
      const a = unwrap(await api.GET('/api/v1/agreements/{agreementId}', path))
      setAgreement((old) => {
        if (old?.agreementType !== a.agreementType) setPerson(emptyPerson(a.agreementType))
        return a
      })
      setChanges({ agreementNumber: a.agreementNumber, documentReference: a.documentReference ?? '', validUntil: a.validUntil })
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
  const saveChanges = (e: FormEvent) => {
    e.preventDefault()
    if (!agreement) return
    const body = {
      agreementNumber: changes.agreementNumber.trim() !== agreement.agreementNumber ? changes.agreementNumber.trim() : undefined,
      documentReference: changes.documentReference.trim() !== (agreement.documentReference ?? '') ? changes.documentReference.trim() : undefined,
      validUntil: changes.validUntil !== agreement.validUntil ? changes.validUntil : undefined,
      expectedVersion: agreement.version,
    }
    void act(async () => unwrap(await api.PATCH('/api/v1/agreements/{agreementId}', { ...path, body })),
      body.validUntil ? 'Saved. Access that ended with the agreement follows the new date.' : 'Saved.')
  }
  const terminate = () => {
    const reason = window.prompt('Reason for terminating the agreement')
    if (reason) void act(async () => unwrap(await api.POST('/api/v1/agreements/{agreementId}/terminate', { ...path, body: { reason } })), 'Agreement terminated; its access is revoked.')
  }
  const fill = (p: KnownPerson) => {
    const preset = agreement ? presetFor(agreement.agreementType) : undefined
    setPerson({
      ...person, firstName: p.firstName, lastName: p.lastName, email: p.email,
      validFrom: p.validFrom ?? person.validFrom, validUntil: p.validUntil ?? person.validUntil,
      role: p.suggestedRole && preset?.role ? p.suggestedRole === preset.role.value : person.role,
    })
  }
  const people = knownPeople(partner)
  const suggestions = matchPeople(people, person).slice(0, 5)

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
          affiliations: person.role && preset.role ? ['PARTNER', preset.role.value] : ['PARTNER'],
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
      setPerson(emptyPerson(agreement!.agreementType))
      setNotice(created.status === 'MANUAL_REVIEW'
        ? 'The person partly matches existing records. Resolve the identity before approval.'
        : 'Access request created; confirm it below when ready.')
    })
  }

  if (!agreement) return <ErrorBox message={error} />
  const preset = presetFor(agreement.agreementType)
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
          <form onSubmit={saveChanges} aria-label="Agreement details">
            <h3>Agreement details</h3>
            <div className="form-row">
              <Field label="Agreement number" hint="Number on the signed agreement">
                <input value={changes.agreementNumber} required maxLength={64} pattern="[A-Za-z0-9/._\-]+"
                  onChange={(e) => setChanges({ ...changes, agreementNumber: e.target.value })} />
              </Field>
              <Field label="Document reference" hint="Optional, e.g. register number" className="grow">
                <input value={changes.documentReference} maxLength={200} onChange={(e) => setChanges({ ...changes, documentReference: e.target.value })} />
              </Field>
              <Field label="Valid until">
                <input type="date" value={changes.validUntil} required onChange={(e) => setChanges({ ...changes, validUntil: e.target.value })} />
              </Field>
              <div className="form-actions"><button type="submit" className="secondary">Save details</button></div>
            </div>
          </form>
        )}
        {notice && <p className="notice">{notice}</p>}
        <ErrorBox message={error} />
      </Section>

      <DocumentsSection agreementId={agreementId} canUpload={isManager && open} onError={setError} />

      <Section title="People and access">
        <AccessRequestTable requests={requests} onChanged={load} onError={setError} />
        {isManager && agreement.status === 'PENDING_APPROVAL' && (
          <p className="muted">Approve the agreement above, then add the people (with their personal code) here.</p>
        )}
        {isManager && agreement.status === 'APPROVED' && (
          <>
            <h3>Add a person who does the work</h3>
            <p className="muted">
              The person works under this {agreement.agreementType.toLowerCase()} agreement.
              {people.length > 0 && ' Start typing a name or e-mail to fill in a contact person or a person the partner proposed.'}
            </p>
            <form onSubmit={addPerson} aria-label="Add a person">
              <div className="form-row">
                <Field label="First name"><input value={person.firstName} required autoComplete="off" onChange={(e) => setPerson({ ...person, firstName: e.target.value })} /></Field>
                <Field label="Last name"><input value={person.lastName} required autoComplete="off" onChange={(e) => setPerson({ ...person, lastName: e.target.value })} /></Field>
                <Field label="E-mail" className="grow"><input type="email" value={person.email} required autoComplete="off" onChange={(e) => setPerson({ ...person, email: e.target.value })} /></Field>
              </div>
              {suggestions.length > 0 && (
                <ul className="suggestions" aria-label="Matching people">
                  {suggestions.map((p) => (
                    <li key={p.email}>
                      <button type="button" className="link" onClick={() => fill(p)}>
                        Use {p.firstName} {p.lastName} ({p.email})
                      </button>{' '}<span className="muted">{p.source}</span>
                    </li>
                  ))}
                </ul>
              )}
              <div className="form-row">
                <Field label="Country" hint="Issued the identifier">
                  <input value={person.nationalIdCountry} maxLength={2} size={3} required autoComplete="off"
                    onChange={(e) => setPerson({ ...person, nationalIdCountry: e.target.value.trim().toUpperCase() })} />
                </Field>
                <Field label="Personal code" hint="Stored encrypted; shown masked">
                  <input value={person.nationalId} required autoComplete="off" aria-invalid={person.nationalId !== '' && !nationalIdOk}
                    onChange={(e) => setPerson({ ...person, nationalId: e.target.value.trim() })} />
                </Field>
                <Field label="From"><input type="date" value={person.validFrom} required min={agreement.validFrom} max={agreement.validUntil} onChange={(e) => setPerson({ ...person, validFrom: e.target.value })} /></Field>
                <Field label="Until"><input type="date" value={person.validUntil} required min={agreement.validFrom} max={agreement.validUntil} onChange={(e) => setPerson({ ...person, validUntil: e.target.value })} /></Field>
              </div>
              <fieldset className="extra-access">
                <legend>Role and access</legend>
                {preset.role && (
                  <label className="checkbox">
                    <input type="checkbox" checked={person.role} onChange={(e) => setPerson({ ...person, role: e.target.checked })} />
                    <span>{preset.role.label}</span>
                  </label>
                )}
                <label className="checkbox">
                  <input type="checkbox" checked={person.extraAccess} onChange={(e) => setPerson({ ...person, extraAccess: e.target.checked })} />
                  <span>Access to other systems</span>
                </label>
                {person.extraAccess && (
                  <>
                    <div className="checkbox-row" role="group" aria-label="Systems">
                      {SYSTEMS.map((sys) => (
                        <label key={sys.value} className="checkbox inline">
                          <input type="checkbox" checked={person.systems.includes(sys.value)} onChange={(e) => setPerson({
                            ...person,
                            systems: e.target.checked ? [...person.systems, sys.value] : person.systems.filter((v) => v !== sys.value),
                          })} />
                          <span>{sys.label}</span>
                        </label>
                      ))}
                    </div>
                    {person.systems.includes('OTHER') && (
                      <Field label="Other system(s)">
                        <input value={person.otherSystems} maxLength={200} required onChange={(e) => setPerson({ ...person, otherSystems: e.target.value })} />
                      </Field>
                    )}
                    <Field label="What is needed (optional)" hint={preset.commentHint}>
                      <textarea value={person.comment} maxLength={1000} rows={2} onChange={(e) => setPerson({ ...person, comment: e.target.value })} />
                    </Field>
                  </>
                )}
                <Field label="Portal entitlements (optional)" hint="Comma separated, e.g. APP-TEACHING-PORTAL">
                  <input value={person.entitlements} onChange={(e) => setPerson({ ...person, entitlements: e.target.value })} />
                </Field>
              </fieldset>
              <div className="form-actions"><button type="submit">Request access</button></div>
            </form>
          </>
        )}
      </Section>
    </>
  )
}
