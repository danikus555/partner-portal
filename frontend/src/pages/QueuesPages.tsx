import { useCallback, useEffect, useState } from 'react'
import { accountApi, api, describeError, unwrap, type AccountSchemas, type Schemas } from '../api/client'
import { useSession } from '../auth/AuthContext'
import { formatDate, ErrorBox, Field, Section, StatusBadge } from '../components/ui'
import { AccessRequestTable } from './AccessRequestTable'
import { t } from '../i18n'
import { InitialPasswordPanel } from '../components/credentials'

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
    <Section title={t('Access requests')}>
      <Field label={t('Status')}>
        <select value={status} onChange={(e) => setStatus(e.target.value as Schemas['AccessRequestStatus'] | '')}>
          <option value="">{t('All')}</option>
          {['MANUAL_REVIEW', 'PENDING_APPROVAL', 'APPROVED', 'REVOKED', 'EXPIRED'].map((s) => <option key={s} value={s}>{t(s.replaceAll('_', ' '))}</option>)}
        </select>
      </Field>
      <ErrorBox message={error} />
      <AccessRequestTable requests={page?.items ?? []} onChanged={load} onError={setError} showAgreement />
    </Section>
  )
}

export function ProvisioningPage() {
  const session = useSession()
  const [jobs, setJobs] = useState<AccountSchemas['ProvisioningJobPage']>()
  const [accounts, setAccounts] = useState<AccountSchemas['AccountPage']>()
  const [waiting, setWaiting] = useState<Schemas['AccessRequest'][]>([])
  const [error, setError] = useState<string>()
  const [issued, setIssued] = useState<AccountSchemas['InitialPassword']>()

  const load = useCallback(async () => {
    try {
      setJobs(unwrap(await accountApi.GET('/api/v1/provisioning/jobs', { params: { query: { size: 100 } } })))
      setAccounts(unwrap(await accountApi.GET('/api/v1/accounts', { params: { query: { size: 100 } } })))
      // people added to an agreement get an account only after a manager confirms them
      const pending = await Promise.all((['MANUAL_REVIEW', 'PENDING_APPROVAL'] as const).map(async (status) =>
        unwrap(await api.GET('/api/v1/access-requests', { params: { query: { status, size: 100 } } })).items))
      setWaiting(pending.flat())
    } catch (e) {
      setError(describeError(e))
    }
  }, [])

  useEffect(() => {
    void load()
  }, [load])

  async function issuePassword(account: AccountSchemas['Account']) {
    if (!window.confirm(t('Set a new one-time password for {account}? Any earlier password of this account stops working.', { account: account.accountName ?? '' }))) return
    setError(undefined)
    try {
      setIssued(unwrap(await accountApi.POST('/api/v1/accounts/{accountId}/initial-password', { params: { path: { accountId: account.id } } })))
    } catch (e) {
      setError(describeError(e))
    }
  }

  async function retry(jobId: string) {
    try {
      unwrap(await accountApi.POST('/api/v1/provisioning/jobs/{jobId}/retry', { params: { path: { jobId } } }))
      await load()
    } catch (e) {
      setError(describeError(e))
    }
  }

  return (
    <>
      <Section title={t('Waiting for confirmation ({count})', { count: waiting.length })}>
        <p className="muted">
          {t('People added to an agreement appear under Accounts only after a manager confirms them here or on the agreement page.')}
        </p>
        <AccessRequestTable requests={waiting} onChanged={load} onError={setError} showAgreement />
      </Section>

      <Section title={t('Accounts')} actions={<button className="secondary" onClick={() => void load()}>{t('Refresh')}</button>}>
        <p className="muted">{t('Kept by the account service. Accounts are enabled at 05:00 on the first day and disabled at 23:59 on the last day of a relationship.')}</p>
        <ErrorBox message={error} />
        {issued && <InitialPasswordPanel issued={issued} onClose={() => setIssued(undefined)} />}
        <table>
          <thead><tr><th>{t('Account')}</th><th>{t('Name')}</th><th>{t('Source')}</th><th>{t('Status')}</th><th>{t('Since')}</th><th>{t('Roles')}</th><th>{t('Next activation')}</th><th /></tr></thead>
          <tbody>
            {accounts?.items.map((a) => (
              <tr key={`${a.source}-${a.sourcePersonId}`}>
                <td>{a.accountName}{a.serviceSystem && <><br /><small className="muted">{t('Service account: {system}', { system: `${a.serviceSystem}${a.serviceEnvironment ? ` (${a.serviceEnvironment})` : ''}` })}</small></>}</td>
                <td>{a.displayName}</td>
                <td>{t(a.source.replaceAll('_', ' '))}</td>
                <td><StatusBadge status={a.status} /></td>
                <td>{a.statusSince}</td>
                <td>{a.roles.join(', ')}</td>
                <td>{formatDate(a.nextActivation)}</td>
                <td>{a.status === 'ACTIVE' && session.hasRole('PARTNER_MANAGER') && (
                  <button type="button" className="secondary" onClick={() => void issuePassword(a)}>{t('One-time password')}</button>
                )}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </Section>

      <Section title={t('Directory provisioning')}>
        <p className="muted">{t('Changes to AD / Entra ID, processed asynchronously. Until a directory is connected, the logging adapter confirms them.')}</p>
        <table>
          <thead><tr><th>{t('Requested')}</th><th>{t('Action')}</th><th>{t('Account')}</th><th>{t('Enabled')}</th><th>{t('Activation')}</th><th>{t('Roles')}</th><th>{t('Status')}</th><th /></tr></thead>
          <tbody>
            {jobs?.items.map((j) => (
              <tr key={j.jobId}>
                <td>{formatDate(j.requestedAt)}</td>
                <td>{t(j.action.replaceAll('_', ' '))}</td>
                <td>{j.accountName}</td>
                <td>{j.desiredAccountEnabled ? t('yes') : t('no')}</td>
                <td>{formatDate(j.activationAt)}</td>
                <td>{j.roles?.join(', ')}</td>
                <td><StatusBadge status={j.status} />{j.lastError && <><br /><small className="muted">{j.lastError}</small></>}</td>
                <td>{(j.status === 'FAILED' || j.status === 'DEAD_LETTER') && session.hasRole('PARTNER_MANAGER') && <button onClick={() => retry(j.jobId)}>{t('Retry')}</button>}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </Section>
    </>
  )
}

export function AuditPage() {
  const [page, setPage] = useState<Schemas['AuditEventPage']>()
  const [error, setError] = useState<string>()

  useEffect(() => {
    api.GET('/api/v1/audit-events', { params: { query: { size: 100 } } }).then(unwrap).then(setPage).catch((e) => setError(describeError(e)))
  }, [])

  return (
    <Section title={t('Audit trail')}>
      <ErrorBox message={error} />
      <table>
        <thead><tr><th>{t('Time')}</th><th>{t('Actor')}</th><th>{t('Action')}</th><th>{t('Object')}</th><th>{t('Details')}</th></tr></thead>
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
