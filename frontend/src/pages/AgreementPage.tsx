import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { Link, useParams } from 'react-router-dom'
import { api, describeError, unwrap, type Schemas } from '../api/client'
import { useSession } from '../auth/AuthContext'
import { formatDate, ErrorBox, Field, Section, StatusBadge } from '../components/ui'
import { AccessRequestTable } from './AccessRequestTable'
import { isValidNationalId } from '../validation'
import { DocumentsSection } from './DocumentsSection'
import { presetFor, roleLabel, SYSTEMS, type ExternalSystem } from '../roles'
import { t } from '../i18n'
import { config, parseServiceSystems } from '../config'

const SERVICE_SYSTEMS = parseServiceSystems(config.serviceSystems)
const OTHER_SYSTEM = '__other'

type Person = typeof BLANK & { role: boolean; extraAccess: boolean; systems: ExternalSystem[]; account: 'NAMED' | 'SERVICE' }
const BLANK = {
  firstName: '', lastName: '', email: '', nationalIdCountry: 'EE', nationalId: '', entitlements: '', validFrom: '', validUntil: '',
  otherSystems: '', comment: '', serviceSystem: SERVICE_SYSTEMS[0]?.value ?? OTHER_SYSTEM, serviceSystemOther: '',
}
/** A new person starts with the role and systems that fit the agreement type. */
const emptyPerson = (type: Schemas['AgreementType']): Person => {
  const preset = presetFor(type)
  return { ...BLANK, role: !!preset.role, extraAccess: preset.extraAccess, systems: [...preset.systems], account: 'NAMED' }
}

/** The account name the account service would give, e.g. "{system}.test.partner@tlu.ee" -> "moodle.test.partner@tlu.ee". Only a hint. */
export function accountExample(template: string, values: Record<string, string>): string {
  if (!template) return ''
  return template.replace(/\{(\w+)\}/g, (m, k: string) => (values[k] ?? m)).toLowerCase().replace(/\s+/g, '')
}

/** Someone the portal already knows for this partner: a contact person or a person the partner proposed. */
export interface KnownPerson { firstName: string; lastName: string; email: string; source: string; validFrom?: string; validUntil?: string; suggestedRole?: Schemas['SuggestedRole'] }

export function knownPeople(partner?: Schemas['Partner']): KnownPerson[] {
  if (!partner) return []
  const people: KnownPerson[] = [
    ...partner.proposedWorkers.map((w) => ({ ...w, source: w.suggestedRole ? t('proposed as {role}', { role: t(roleLabel(w.suggestedRole)).toLowerCase() }) : t('proposed by the partner') })),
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
  const approve = () => act(async () => unwrap(await api.POST('/api/v1/agreements/{agreementId}/approve', path)), t('Agreement approved.'))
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
      body.validUntil ? t('Saved. Access that ended with the agreement follows the new date.') : t('Saved.'))
  }
  const terminate = () => {
    const reason = window.prompt(t('Reason for terminating the agreement'))
    if (reason) void act(async () => unwrap(await api.POST('/api/v1/agreements/{agreementId}/terminate', { ...path, body: { reason } })), t('Agreement terminated; its access is revoked.'))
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
  const serviceSystem = person.serviceSystem === OTHER_SYSTEM ? person.serviceSystemOther.trim().toLowerCase() : person.serviceSystem
  const namedExample = accountExample(config.namedAccountTemplate, { firstName: person.firstName || t('name'), lastName: person.lastName || t('surname') })
  const serviceExample = accountExample(config.serviceAccountTemplate, { system: serviceSystem || t('system') })

  const addPerson = (e: FormEvent) => {
    e.preventDefault()
    if (!nationalIdOk) {
      setError(person.nationalIdCountry === 'EE' ? t('An Estonian personal code has 11 digits.') : t('Enter the national identifier and its 2-letter country code.'))
      return
    }
    if (person.account === 'SERVICE' && !/^[a-z0-9-]{1,32}$/.test(serviceSystem)) {
      setError(t('Give the system as 1-32 lowercase letters, digits or dashes, e.g. moodle.'))
      return
    }
    if (person.extraAccess && person.systems.includes('OTHER') && !person.otherSystems.trim()) {
      setError(t('Name the other system.'))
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
          serviceSystem: person.account === 'SERVICE' ? serviceSystem : undefined,
        },
      }))
      setPerson(emptyPerson(agreement!.agreementType))
      setNotice(created.status === 'MANUAL_REVIEW'
        ? t('The person partly matches existing records. Resolve the identity before approval.')
        : t('Access request created; confirm it below when ready.'))
    })
  }

  if (!agreement) return <ErrorBox message={error} />
  const preset = presetFor(agreement.agreementType)
  const isManager = session.hasRole('PARTNER_MANAGER')
  const open = agreement.status === 'APPROVED' || agreement.status === 'PENDING_APPROVAL'

  return (
    <>
      <Section title={t('Agreement {number}', { number: agreement.agreementNumber })}
        actions={<>
          {agreement.status === 'PENDING_APPROVAL' && isManager && <button onClick={approve}>{t('Approve')}</button>}
          {open && isManager && <button className="secondary" onClick={terminate}>{t('Terminate')}</button>}
        </>}>
        <dl className="facts">
          <dt>{t('Partner')}</dt><dd>{partner && <Link to={`/staff/partners/${partner.id}`}>{partner.organization.name}</Link>}</dd>
          <dt>{t('Type')}</dt><dd>{t(agreement.agreementType)}</dd>
          <dt>{t('Valid')}</dt><dd>{agreement.validFrom} – {agreement.validUntil}</dd>
          <dt>{t('Status')}</dt><dd><StatusBadge status={agreement.status} /></dd>
          <dt>{t('{org} sponsor')}</dt><dd>{agreement.responsiblePersonId}</dd>
          <dt>{t('Created')}</dt><dd>{agreement.createdBy}, {formatDate(agreement.createdAt)}</dd>
          {agreement.approvedBy && (<><dt>{t('Approved')}</dt><dd>{agreement.approvedBy}, {formatDate(agreement.approvedAt)} ({t('version {n}', { n: agreement.approvedVersion })})</dd></>)}
          {agreement.documentReference && (<><dt>{t('Document')}</dt><dd>{agreement.documentReference}</dd></>)}
          {agreement.terminationReason && (<><dt>{t('Termination reason')}</dt><dd>{agreement.terminationReason}</dd></>)}
        </dl>
        {open && isManager && (
          <form onSubmit={saveChanges} aria-label={t('Agreement details')}>
            <h3>{t('Agreement details')}</h3>
            <div className="form-row">
              <Field label={t('Agreement number')} hint={t('Number on the signed agreement')}>
                <input value={changes.agreementNumber} required maxLength={64} pattern="[A-Za-z0-9/._\-]+"
                  onChange={(e) => setChanges({ ...changes, agreementNumber: e.target.value })} />
              </Field>
              <Field label={t('Document reference')} hint={t('Optional, e.g. register number')} className="grow">
                <input value={changes.documentReference} maxLength={200} onChange={(e) => setChanges({ ...changes, documentReference: e.target.value })} />
              </Field>
              <Field label={t('Valid until')}>
                <input type="date" value={changes.validUntil} required onChange={(e) => setChanges({ ...changes, validUntil: e.target.value })} />
              </Field>
              <div className="form-actions"><button type="submit" className="secondary">{t('Save details')}</button></div>
            </div>
          </form>
        )}
        {notice && <p className="notice">{notice}</p>}
        <ErrorBox message={error} />
      </Section>

      <DocumentsSection agreementId={agreementId} canUpload={isManager && open} onError={setError} />

      <Section title={t('People and access')}>
        <AccessRequestTable requests={requests} onChanged={load} onError={setError} />
        {isManager && agreement.status === 'PENDING_APPROVAL' && (
          <p className="muted">{t('Approve the agreement above, then add the people (with their personal code) here.')}</p>
        )}
        {isManager && agreement.status === 'APPROVED' && (
          <>
            <h3>{t('Add a person who does the work')}</h3>
            <p className="muted">
              {t('The person works under this agreement ({type}).', { type: t(agreement.agreementType).toLowerCase() })}
              {people.length > 0 && <> {t('Start typing a name or e-mail to fill in a contact person or a person the partner proposed.')}</>}
            </p>
            <form onSubmit={addPerson} aria-label={t('Add a person')}>
              <div className="form-row">
                <Field label={t('First name')}><input value={person.firstName} required autoComplete="off" onChange={(e) => setPerson({ ...person, firstName: e.target.value })} /></Field>
                <Field label={t('Last name')}><input value={person.lastName} required autoComplete="off" onChange={(e) => setPerson({ ...person, lastName: e.target.value })} /></Field>
                <Field label={t('E-mail')} className="grow"><input type="email" value={person.email} required autoComplete="off" onChange={(e) => setPerson({ ...person, email: e.target.value })} /></Field>
              </div>
              {suggestions.length > 0 && (
                <ul className="suggestions" aria-label={t('Matching people')}>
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
                <Field label={t('Country')} hint={t('Issued the identifier')}>
                  <input value={person.nationalIdCountry} maxLength={2} size={3} required autoComplete="off"
                    onChange={(e) => setPerson({ ...person, nationalIdCountry: e.target.value.trim().toUpperCase() })} />
                </Field>
                <Field label={t('Personal code')} hint={t('Stored encrypted; shown masked')}>
                  <input value={person.nationalId} required autoComplete="off" aria-invalid={person.nationalId !== '' && !nationalIdOk}
                    onChange={(e) => setPerson({ ...person, nationalId: e.target.value.trim() })} />
                </Field>
                <Field label={t('From')}><input type="date" value={person.validFrom} required min={agreement.validFrom} max={agreement.validUntil} onChange={(e) => setPerson({ ...person, validFrom: e.target.value })} /></Field>
                <Field label={t('Until')}><input type="date" value={person.validUntil} required min={agreement.validFrom} max={agreement.validUntil} onChange={(e) => setPerson({ ...person, validUntil: e.target.value })} /></Field>
              </div>
              <fieldset className="extra-access">
                <legend>{t('Account')}</legend>
                <div className="checkbox-row" role="radiogroup" aria-label={t('Account type')}>
                  <label className="checkbox inline">
                    <input type="radio" name="account" checked={person.account === 'NAMED'} onChange={() => setPerson({ ...person, account: 'NAMED' })} />
                    <span>{t('Named account')}{namedExample && <small className="muted"> ({namedExample})</small>}</span>
                  </label>
                  <label className="checkbox inline">
                    <input type="radio" name="account" checked={person.account === 'SERVICE'} onChange={() => setPerson({ ...person, account: 'SERVICE' })} />
                    <span>{t('Service account for a system')}</span>
                  </label>
                </div>
                {person.account === 'SERVICE' && (
                  <div className="grid">
                    <Field label={t('System')} hint={serviceExample ? t('Account name: {name}', { name: serviceExample }) : t('The person above is responsible for the account')}>
                      <select value={person.serviceSystem} onChange={(e) => setPerson({ ...person, serviceSystem: e.target.value })}>
                        {SERVICE_SYSTEMS.map((s) => <option key={s.value} value={s.value}>{s.label}</option>)}
                        <option value={OTHER_SYSTEM}>{t('Other')}</option>
                      </select>
                    </Field>
                    {person.serviceSystem === OTHER_SYSTEM && (
                      <Field label={t('System name')} hint={t('Lowercase letters, digits or dashes, e.g. library')}>
                        <input value={person.serviceSystemOther} maxLength={32} required pattern="[a-z0-9-]{1,32}"
                          onChange={(e) => setPerson({ ...person, serviceSystemOther: e.target.value.trim().toLowerCase() })} />
                      </Field>
                    )}
                  </div>
                )}
              </fieldset>
              <fieldset className="extra-access">
                <legend>{t('Role and access')}</legend>
                {preset.role && (
                  <label className="checkbox">
                    <input type="checkbox" checked={person.role} onChange={(e) => setPerson({ ...person, role: e.target.checked })} />
                    <span>{t(preset.role.label)}</span>
                  </label>
                )}
                <label className="checkbox">
                  <input type="checkbox" checked={person.extraAccess} onChange={(e) => setPerson({ ...person, extraAccess: e.target.checked })} />
                  <span>{t('Access to other systems')}</span>
                </label>
                {person.extraAccess && (
                  <>
                    <div className="checkbox-row" role="group" aria-label={t('Systems')}>
                      {SYSTEMS.map((sys) => (
                        <label key={sys.value} className="checkbox inline">
                          <input type="checkbox" checked={person.systems.includes(sys.value)} onChange={(e) => setPerson({
                            ...person,
                            systems: e.target.checked ? [...person.systems, sys.value] : person.systems.filter((v) => v !== sys.value),
                          })} />
                          <span>{t(sys.label)}</span>
                        </label>
                      ))}
                    </div>
                    {person.systems.includes('OTHER') && (
                      <Field label={t('Other system(s)')}>
                        <input value={person.otherSystems} maxLength={200} required onChange={(e) => setPerson({ ...person, otherSystems: e.target.value })} />
                      </Field>
                    )}
                    <Field label={t('What is needed (optional)')} hint={t(preset.commentHint)}>
                      <textarea value={person.comment} maxLength={1000} rows={2} onChange={(e) => setPerson({ ...person, comment: e.target.value })} />
                    </Field>
                  </>
                )}
                <Field label={t('Portal entitlements (optional)')} hint={t('Comma separated, e.g. APP-TEACHING-PORTAL')}>
                  <input value={person.entitlements} onChange={(e) => setPerson({ ...person, entitlements: e.target.value })} />
                </Field>
              </fieldset>
              <div className="form-actions"><button type="submit">{t('Request access')}</button></div>
            </form>
          </>
        )}
      </Section>
    </>
  )
}
