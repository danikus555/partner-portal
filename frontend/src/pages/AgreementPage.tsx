import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { agreementTypeLabel } from '../components/WorkTypeFields'
import { Link, useParams } from 'react-router-dom'
import { api, describeError, unwrap, type Schemas } from '../api/client'
import { useSession } from '../auth/AuthContext'
import { formatDate, ErrorBox, Field, Section, StatusBadge } from '../components/ui'
import { AccessRequestTable } from './AccessRequestTable'
import { isValidNationalId } from '../validation'
import { DocumentsSection } from './DocumentsSection'
import { ENVIRONMENTS, presetFor, roleLabel, SYSTEMS, type ExternalSystem, type FunctionalRole, type SystemEnvironment } from '../roles'
import { t } from '../i18n'
import { config, parseServiceSystems } from '../config'

const SERVICE_SYSTEMS = parseServiceSystems(config.serviceSystems)
const OTHER_SYSTEM = '__other'

export type Person = typeof BLANK & {
  role: FunctionalRole | 'NONE'
  systems: ExternalSystem[]
  environments: SystemEnvironment[]
  account: 'NAMED' | 'SERVICE'
}
const BLANK = {
  firstName: '', lastName: '', email: '', nationalIdCountry: 'EE', nationalId: '', entitlements: '', validFrom: '', validUntil: '',
  otherSystems: '', comment: '', serviceSystem: SERVICE_SYSTEMS[0]?.value ?? OTHER_SYSTEM, serviceSystemOther: '',
}
/** A new person starts with the role and systems that fit the agreement type. */
export const emptyPerson = (type: Schemas['AgreementType']): Person => {
  const preset = presetFor(type)
  return { ...BLANK, role: preset.role ?? 'NONE', systems: [...preset.systems], environments: [], account: 'NAMED' }
}

const serviceSystemOf = (p: Person) => (p.serviceSystem === OTHER_SYSTEM ? p.serviceSystemOther.trim().toLowerCase() : p.serviceSystem)

/** The first problem with the role and access part of the form, as a key for t(); undefined when it is fine. */
export function roleAccessProblem(type: Schemas['AgreementType'], p: Person): string | undefined {
  const preset = presetFor(type)
  if (p.role === 'NONE' || !preset.roles.includes(p.role)) return undefined
  const service = p.role === 'DEVELOPER' && p.account === 'SERVICE'
  if (service && !/^[a-z0-9-]{1,32}$/.test(serviceSystemOf(p))) return 'Give the system as 1-32 lowercase letters, digits or dashes, e.g. moodle.'
  if (!service && p.systems.includes('OTHER') && !p.otherSystems.trim()) return 'Name the other system.'
  if (p.role === 'DEVELOPER' && (service || p.systems.length > 0) && p.environments.length === 0) return 'Choose the TEST or LIVE environment, or both.'
  return undefined
}

/**
 * The access requests to send for the form. Usually one; a developer's service (machine-to-machine)
 * account is one account per environment, so TEST and LIVE together make two requests.
 */
export function accessRequestBodies(agreementId: string, type: Schemas['AgreementType'], p: Person): Schemas['CreateAccessRequest'][] {
  const preset = presetFor(type)
  const role = p.role !== 'NONE' && preset.roles.includes(p.role) ? p.role : undefined
  const base: Schemas['CreateAccessRequest'] = {
    agreementId,
    person: {
      firstName: p.firstName.trim(), lastName: p.lastName.trim(), email: p.email.trim(),
      nationalIdentifier: { country: p.nationalIdCountry, value: p.nationalId },
    },
    affiliations: role ? ['PARTNER', role] : ['PARTNER'],
    requestedEntitlements: p.entitlements.split(',').map((s) => s.trim().toUpperCase()).filter(Boolean),
    validFrom: p.validFrom,
    validUntil: p.validUntil,
  }
  if (!role) return [base]
  const comment = p.comment.trim() || undefined
  if (role === 'DEVELOPER' && p.account === 'SERVICE') {
    return ENVIRONMENTS.filter((env) => p.environments.includes(env)).map((env) => ({
      ...base,
      serviceSystem: serviceSystemOf(p),
      serviceEnvironment: env,
      additionalAccess: comment ? { comment } : undefined,
    }))
  }
  const systems = p.systems
  const requested = systems.length > 0 || comment
  return [{
    ...base,
    additionalAccess: requested ? {
      systems,
      otherSystems: systems.includes('OTHER') ? p.otherSystems.trim() : undefined,
      comment,
      environments: role === 'DEVELOPER' && systems.length > 0 ? ENVIRONMENTS.filter((env) => p.environments.includes(env)) : undefined,
    } : undefined,
  }]
}

/** The account name the account service would give, e.g. "{system}.test.{partner}@tlu.ee" -> "moodle.test.virosoft@tlu.ee". Only a hint. */
export function accountExample(template: string, values: Record<string, string>): string {
  if (!template) return ''
  return template.replace(/\{(\w+)\}/g, (m, k: string) => (values[k] ?? m)).toLowerCase().replace(/\s+/g, '')
}

const LEGAL_FORMS = new Set(['ou', 'as', 'mtu', 'sa', 'tu', 'uu', 'fie', 'ky', 'oy', 'oyj', 'ab', 'ltd', 'llc', 'inc', 'gmbh', 'ag', 'sia', 'uab', 'plc', 'bv', 'nv'])

/** Short form of a partner organisation in a service account name, as the account service makes it: "Virosoft OÜ" -> "virosoft". */
export function partnerSlug(name?: string): string {
  if (!name?.trim()) return 'partner'
  const words = name.toLowerCase().normalize('NFD').replace(/\p{M}+/gu, '')
    .replace(/[.,&/_\s]+/g, '-').replace(/[^a-z0-9-]/g, '').split('-').filter(Boolean)
  const kept = words.filter((w) => !LEGAL_FORMS.has(w))
  const use = kept.length ? kept : words
  if (!use.length) return 'partner'
  let slug = use[0].slice(0, 24)
  for (const w of use.slice(1)) {
    if (slug.length + 1 + w.length > 24) break
    slug += '-' + w
  }
  return slug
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
  const [changes, setChanges] = useState({ agreementNumber: '', documentReference: '', validUntil: '', description: '' })
  const [person, setPerson] = useState<Person>(emptyPerson('OTHER'))

  const load = useCallback(async () => {
    try {
      const path = { params: { path: { agreementId } } }
      const a = unwrap(await api.GET('/api/v1/agreements/{agreementId}', path))
      setAgreement((old) => {
        if (old?.agreementType !== a.agreementType) setPerson(emptyPerson(a.agreementType))
        return a
      })
      setChanges({ agreementNumber: a.agreementNumber, documentReference: a.documentReference ?? '', validUntil: a.validUntil, description: a.description ?? '' })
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
      description: changes.description.trim() !== (agreement.description ?? '') ? changes.description.trim() : undefined,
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
      role: p.suggestedRole && preset?.roles.includes(p.suggestedRole as FunctionalRole) ? (p.suggestedRole as FunctionalRole) : person.role,
    })
  }
  const people = knownPeople(partner)
  const suggestions = matchPeople(people, person).slice(0, 5)

  const nationalIdOk = isValidNationalId(person.nationalIdCountry, person.nationalId)
  const serviceSystem = serviceSystemOf(person)
  const namedExample = accountExample(config.namedAccountTemplate, { firstName: person.firstName || t('name'), lastName: person.lastName || t('surname') })
  const serviceExamples = ENVIRONMENTS.filter((env) => person.environments.includes(env))
    .map((env) => accountExample(config.serviceAccountTemplates[env] ?? '', { system: serviceSystem || t('system'), partner: partnerSlug(partner?.organization.name) }))
    .filter(Boolean)

  const addPerson = (e: FormEvent) => {
    e.preventDefault()
    if (!nationalIdOk) {
      setError(person.nationalIdCountry === 'EE' ? t('An Estonian personal code has 11 digits.') : t('Enter the national identifier and its 2-letter country code.'))
      return
    }
    const problem = roleAccessProblem(agreement!.agreementType, person)
    if (problem) {
      setError(t(problem))
      return
    }
    void act(async () => {
      const bodies = accessRequestBodies(agreementId!, agreement!.agreementType, person)
      let review = false
      for (const body of bodies) {
        const created = unwrap(await api.POST('/api/v1/access-requests', { body }))
        review = review || created.status === 'MANUAL_REVIEW'
      }
      setPerson(emptyPerson(agreement!.agreementType))
      setNotice(review
        ? t('The person partly matches existing records. Resolve the identity before approval.')
        : bodies.length > 1 ? t('{count} access requests created (one per environment); confirm them below.', { count: bodies.length })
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
          <dt>{t('Type')}</dt><dd>{agreementTypeLabel(agreement.agreementType)}</dd>
          {agreement.description && (<><dt>{t('Work')}</dt><dd>{agreement.description}</dd></>)}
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
            <Field label={t('Work description')} hint={t('What the work is, e.g. lectures of mathematics or cleaning')}>
              <input value={changes.description} maxLength={500} onChange={(e) => setChanges({ ...changes, description: e.target.value })} />
            </Field>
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
              {t('The person works under this agreement ({type}).', { type: agreementTypeLabel(agreement.agreementType).toLowerCase() })}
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
              {preset.roles.length === 0 ? (
                <p className="muted">{t('This agreement gives a named account ({example}) without a role or access to other systems.', { example: namedExample || t('name.surname') })}</p>
              ) : (
                <fieldset className="extra-access">
                  <legend>{t('Role and access')}</legend>
                  <div className="checkbox-row" role="radiogroup" aria-label={t('Role')}>
                    {(['NONE', ...preset.roles] as const).map((r) => (
                      <label key={r} className="checkbox inline">
                        <input type="radio" name="role" checked={person.role === r} onChange={() => setPerson({ ...person, role: r })} />
                        <span>{r === 'NONE' ? t('Partner only') : t(roleLabel(r))}</span>
                      </label>
                    ))}
                  </div>
                  {person.role === 'DEVELOPER' && (
                    <>
                      <div className="checkbox-row" role="radiogroup" aria-label={t('Account type')}>
                        <label className="checkbox inline">
                          <input type="radio" name="account" checked={person.account === 'NAMED'} onChange={() => setPerson({ ...person, account: 'NAMED' })} />
                          <span>{t('Personal named account')}{namedExample && <small className="muted"> ({namedExample})</small>}</span>
                        </label>
                        <label className="checkbox inline">
                          <input type="radio" name="account" checked={person.account === 'SERVICE'} onChange={() => setPerson({ ...person, account: 'SERVICE' })} />
                          <span>{t('Service account (machine-to-machine)')}</span>
                        </label>
                      </div>
                      {person.account === 'SERVICE' && (
                        <div className="grid">
                          <Field label={t('System')} hint={t('The person above is responsible for the account')}>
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
                    </>
                  )}
                  {person.role !== 'NONE' && !(person.role === 'DEVELOPER' && person.account === 'SERVICE') && (
                    <>
                      <span className="group-label">{t('Access to other systems')}</span>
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
                    </>
                  )}
                  {person.role === 'DEVELOPER' && (
                    <>
                      <span className="group-label">{t('Environment')}</span>
                      <div className="checkbox-row" role="group" aria-label={t('Environment')}>
                        {ENVIRONMENTS.map((env) => (
                          <label key={env} className="checkbox inline">
                            <input type="checkbox" checked={person.environments.includes(env)} onChange={(e) => setPerson({
                              ...person,
                              environments: e.target.checked ? [...person.environments, env] : person.environments.filter((v) => v !== env),
                            })} />
                            <span>{env === 'TEST' ? t('Test') : t('Live')}</span>
                          </label>
                        ))}
                      </div>
                      {person.account === 'SERVICE' && serviceExamples.length > 0 && (
                        <small className="muted">{t('Accounts to be created: {names}', { names: serviceExamples.join(', ') })}</small>
                      )}
                    </>
                  )}
                  {person.role !== 'NONE' && (
                    <Field label={t('What is needed (optional)')} hint={t(preset.commentHint)}>
                      <textarea value={person.comment} maxLength={1000} rows={2} onChange={(e) => setPerson({ ...person, comment: e.target.value })} />
                    </Field>
                  )}
                </fieldset>
              )}
              <Field label={t('Portal entitlements (optional)')} hint={t('Comma separated, e.g. APP-TEACHING-PORTAL')}>
                <input value={person.entitlements} onChange={(e) => setPerson({ ...person, entitlements: e.target.value })} />
              </Field>
              <div className="form-actions"><button type="submit">{t('Request access')}</button></div>
            </form>
          </>
        )}
      </Section>
    </>
  )
}
