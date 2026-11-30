import { useCallback, useEffect, useState } from 'react'
import { api, describeError, unwrap, type Schemas } from '../api/client'
import { useSession } from '../auth/AuthContext'
import { formatDate, ErrorBox, Field, Section, StatusBadge } from '../components/ui'
import { AccessRequestTable } from './AccessRequestTable'

export function AccessRequestsPage() {
  const [status, setStatus] = useState<Schemas['AccessRequestStatus'] | ''>('PENDING_APPROVAL')
  const [page, setPage] = useState<Schemas['AccessRequestPage']>()
  const [error, setError] = useState<string>()

  const load = useCallback(async () => {
    try {
      setPage(unwrap(await api.GET('/api/v1/access-requests', { params: { query: { status: status || undefined, size: 100 } } })))
    } catch (e) {
      setError(describeError(e))
    }
  }, [status])

  useEffect(() => {
    void load()
  }, [load])

  return (
    <Section title="Access requests">
      <Field label="Status">
        <select value={status} onChange={(e) => setStatus(e.target.value as Schemas['AccessRequestStatus'] | '')}>
          <option value="">All</option>
          {['MANUAL_REVIEW', 'PENDING_APPROVAL', 'APPROVED', 'REVOKED', 'EXPIRED'].map((s) => <option key={s} value={s}>{s.replaceAll('_', ' ')}</option>)}
        </select>
      </Field>
      <ErrorBox message={error} />
      <AccessRequestTable requests={page?.items ?? []} onChanged={load} onError={setError} showAgreement />
    </Section>
  )
}

export function ProvisioningPage() {
  const session = useSession()
  const [page, setPage] = useState<Schemas['ProvisioningJobPage']>()
  const [error, setError] = useState<string>()

  const load = useCallback(async () => {
    try {
      setPage(unwrap(await api.GET('/api/v1/provisioning/jobs', { params: { query: { size: 100 } } })))
    } catch (e) {
      setError(describeError(e))
    }
  }, [])

  useEffect(() => {
    void load()
  }, [load])

  async function retry(jobId: string) {
    try {
      unwrap(await api.POST('/api/v1/provisioning/jobs/{jobId}/retry', { params: { path: { jobId } } }))
      await load()
    } catch (e) {
      setError(describeError(e))
    }
  }

  return (
    <Section title="Directory provisioning" actions={<button className="secondary" onClick={() => void load()}>Refresh</button>}>
      <p className="muted">Desired changes to AD / Entra ID, processed asynchronously. Until a directory is connected, the logging adapter confirms them.</p>
      <ErrorBox message={error} />
      <table>
        <thead><tr><th>Requested</th><th>Action</th><th>Person</th><th>Enabled</th><th>Activation</th><th>Roles</th><th>Status</th><th /></tr></thead>
        <tbody>
          {page?.items.map((j) => (
            <tr key={j.jobId}>
              <td>{formatDate(j.requestedAt)}</td>
              <td>{j.action.replaceAll('_', ' ')}</td>
              <td><code>{j.personId.slice(0, 8)}</code></td>
              <td>{j.desiredAccountEnabled ? 'yes' : 'no'}</td>
              <td>{formatDate(j.activationAt)}</td>
              <td>{j.roles?.join(', ')}</td>
              <td><StatusBadge status={j.status} />{j.lastError && <><br /><small className="muted">{j.lastError}</small></>}</td>
              <td>{(j.status === 'FAILED' || j.status === 'DEAD_LETTER') && session.hasRole('ACCESS_APPROVER') && <button onClick={() => retry(j.jobId)}>Retry</button>}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </Section>
  )
}

export function AuditPage() {
  const [page, setPage] = useState<Schemas['AuditEventPage']>()
  const [error, setError] = useState<string>()

  useEffect(() => {
    api.GET('/api/v1/audit-events', { params: { query: { size: 100 } } }).then(unwrap).then(setPage).catch((e) => setError(describeError(e)))
  }, [])

  return (
    <Section title="Audit trail">
      <ErrorBox message={error} />
      <table>
        <thead><tr><th>Time</th><th>Actor</th><th>Action</th><th>Object</th><th>Details</th></tr></thead>
        <tbody>
          {page?.items.map((e) => (
            <tr key={e.id}>
              <td>{formatDate(e.occurredAt)}</td><td>{e.actor}</td><td>{e.action}</td>
              <td>{e.aggregateType} <code>{e.aggregateId.slice(0, 8)}</code></td>
              <td><small>{Object.entries(e.details ?? {}).map(([k, v]) => `${k}=${v}`).join(', ')}</small></td>
            </tr>
          ))}
        </tbody>
      </table>
    </Section>
  )
}
