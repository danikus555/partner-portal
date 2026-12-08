import { Link } from 'react-router-dom'
import { api, describeError, unwrap, type Schemas } from '../api/client'
import { useSession } from '../auth/AuthContext'
import { StatusBadge } from '../components/ui'

const AFFILIATION: Record<string, string> = { PARTNER: 'Partner', LECTURER: 'Lecturer', DEVELOPER: 'Developer' }

interface Props {
  requests: Schemas['AccessRequest'][]
  onChanged: () => void
  onError: (message: string) => void
  showAgreement?: boolean
}

export function AccessRequestTable({ requests, onChanged, onError, showAgreement }: Props) {
  const session = useSession()
  const isManager = session.hasRole('PARTNER_MANAGER')

  async function run(action: () => Promise<unknown>) {
    try {
      await action()
      onChanged()
    } catch (e) {
      onError(describeError(e))
    }
  }

  const path = (id: string) => ({ params: { path: { accessRequestId: id } } })
  const approve = (id: string) => run(async () => unwrap(await api.POST('/api/v1/access-requests/{accessRequestId}/approve', path(id))))
  const revoke = (id: string) => {
    const reason = window.prompt('Reason for revoking access')
    if (reason) void run(async () => unwrap(await api.POST('/api/v1/access-requests/{accessRequestId}/revoke', { ...path(id), body: { reason } })))
  }
  const resolve = (id: string, body: Schemas['ResolveIdentityRequest']) =>
    run(async () => unwrap(await api.POST('/api/v1/access-requests/{accessRequestId}/resolve-identity', { ...path(id), body })))

  if (requests.length === 0) return <p className="muted">No access requests.</p>
  return (
    <table>
      <thead>
        <tr><th>Person</th>{showAgreement && <th>Agreement</th>}<th>Roles</th><th>Valid</th><th>Status</th><th>Identity</th><th /></tr>
      </thead>
      <tbody>
        {requests.map((r) => (
          <tr key={r.id}>
            <td>{r.person.firstName} {r.person.lastName}<br /><small className="muted">{r.person.email}{r.person.nationalIdentifierMasked && <> · {r.person.nationalIdentifierMasked}</>}</small></td>
            {showAgreement && <td><Link to={`/staff/agreements/${r.agreementId}`}>open</Link></td>}
            <td>
              {r.affiliations.map((a) => AFFILIATION[a] ?? a).join(', ')}
              {r.requestedEntitlements.length > 0 && <><br /><small className="muted">{r.requestedEntitlements.join(', ')}</small></>}
              {r.additionalAccess && (
                <><br /><small>Also: {[...(r.additionalAccess.systems ?? []).filter((s) => s !== 'OTHER').map((s) => (s === 'OIS' ? 'ÕIS' : 'Moodle')),
                  ...(r.additionalAccess.otherSystems ? [r.additionalAccess.otherSystems] : [])].join(', ')}
                {r.additionalAccess.comment && <> · {r.additionalAccess.comment}</>}</small></>
              )}
            </td>
            <td>{r.validFrom} – {r.validUntil}</td>
            <td><StatusBadge status={r.status} /></td>
            <td>
              {r.identityMatch.replaceAll('_', ' ').toLowerCase()}
              {r.status === 'MANUAL_REVIEW' && isManager && (
                <div className="resolve">
                  {r.candidatePersonIds?.map((c) => (
                    <button key={c} className="link" onClick={() => resolve(r.id, { existingPersonId: c })}>Same as {c.slice(0, 8)}</button>
                  ))}
                  <button className="link" onClick={() => resolve(r.id, { createNewPerson: true })}>New person</button>
                </div>
              )}
            </td>
            <td className="actions">
              {r.status === 'PENDING_APPROVAL' && isManager && <button onClick={() => approve(r.id)}>Approve</button>}
              {['PENDING_APPROVAL', 'APPROVED', 'MANUAL_REVIEW'].includes(r.status) && isManager && (
                <button className="secondary" onClick={() => revoke(r.id)}>Revoke</button>
              )}
            </td>
          </tr>
        ))}
      </tbody>
    </table>
  )
}
