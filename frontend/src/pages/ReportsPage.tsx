import { useEffect, useState, type FormEvent } from 'react'
import { api, describeError, downloadFile, unwrap, type Schemas } from '../api/client'
import { useSession } from '../auth/AuthContext'
import { BarChart, PieChart } from '../components/charts'
import { ErrorBox, Field, formatDate, Section } from '../components/ui'

type ReportName = Schemas['ReportName']
type Period = Schemas['ReportPeriod']
type Format = Schemas['ReportFormat']

const REPORTS: { value: ReportName; label: string }[] = [
  { value: 'SUMMARY', label: 'Summary (all)' },
  { value: 'ACCOUNTS', label: 'People and accounts' },
  { value: 'AGREEMENTS', label: 'Agreements' },
  { value: 'COMPANIES', label: 'Companies' },
]
const PERIODS: { value: Period; label: string }[] = [
  { value: 'WEEK', label: 'Week' },
  { value: 'MONTH', label: 'Month' },
  { value: 'YEAR', label: 'Year' },
  { value: 'CUSTOM', label: 'Dates' },
]
const today = () => new Date().toISOString().slice(0, 10)

/** Query parameters shared by the JSON report and the file downloads (the same API the UI uses). */
export function reportQuery(f: { period: Period; date: string; from: string; until: string; partnerId: string }) {
  const q: Record<string, string> = { period: f.period }
  if (f.period === 'CUSTOM') {
    q.from = f.from
    q.until = f.until
  } else {
    q.date = f.date
  }
  if (f.partnerId) q.partnerId = f.partnerId
  return q
}

export function ReportsPage() {
  const session = useSession()
  const auditor = session.hasRole('AUDITOR')
  const [form, setForm] = useState({ report: 'SUMMARY' as ReportName, period: 'MONTH' as Period, date: today(), from: today(), until: today(), partnerId: '' })
  const [companies, setCompanies] = useState<Schemas['Partner'][]>([])
  const [report, setReport] = useState<Schemas['Report']>()
  const [error, setError] = useState<string>()
  const [busy, setBusy] = useState(false)

  useEffect(() => {
    api.GET('/api/v1/partners', { params: { query: { size: 100 } } }).then(unwrap).then((p) => setCompanies(p.items)).catch(() => undefined)
  }, [])

  async function generate(e?: FormEvent) {
    e?.preventDefault()
    setError(undefined)
    setBusy(true)
    try {
      setReport(unwrap(await api.GET('/api/v1/reports/{reportName}', {
        params: { path: { reportName: form.report }, query: reportQuery(form) as never },
      })))
    } catch (err) {
      setError(describeError(err))
    } finally {
      setBusy(false)
    }
  }

  async function download(format: Format) {
    setError(undefined)
    const query = new URLSearchParams({ ...reportQuery(form), format }).toString()
    const name = `report-${form.report.toLowerCase()}-${report?.from ?? ''}-${report?.until ?? ''}.${format.toLowerCase()}`
    await downloadFile(`/api/v1/reports/${form.report}/export?${query}`, name).catch((err) => setError(describeError(err)))
  }

  return (
    <>
      <Section title="Reports">
        <p className="muted">
          {auditor
            ? 'As auditor you see people with names, e-mails and masked personal codes. Treat the files as personal data.'
            : 'People are shown by user name only, without names or personal codes. The auditor can see more detail.'}
          {' '}Every report is recorded in the audit trail.
        </p>
        <form onSubmit={generate} aria-label="Report settings">
          <div className="form-row">
            <Field label="Report">
              <select value={form.report} onChange={(e) => setForm({ ...form, report: e.target.value as ReportName })}>
                {REPORTS.map((r) => <option key={r.value} value={r.value}>{r.label}</option>)}
              </select>
            </Field>
            <Field label="Company">
              <select value={form.partnerId} onChange={(e) => setForm({ ...form, partnerId: e.target.value })}>
                <option value="">All companies</option>
                {companies.map((c) => <option key={c.id} value={c.id}>{c.organization.name}</option>)}
              </select>
            </Field>
            <fieldset className="segmented">
              <legend>Period</legend>
              <div className="segmented-options">
              {PERIODS.map((p) => (
                <label key={p.value} className={form.period === p.value ? 'selected' : ''}>
                  <input type="radio" name="period" value={p.value} checked={form.period === p.value} onChange={() => setForm({ ...form, period: p.value })} />
                  {p.label}
                </label>
              ))}
              </div>
            </fieldset>
            {form.period === 'CUSTOM' ? (
              <>
                <Field label="Start"><input type="date" value={form.from} required onChange={(e) => setForm({ ...form, from: e.target.value })} /></Field>
                <Field label="End"><input type="date" value={form.until} min={form.from} required onChange={(e) => setForm({ ...form, until: e.target.value })} /></Field>
              </>
            ) : (
              <Field label={`A day in the ${form.period.toLowerCase()}`}>
                <input type="date" value={form.date} required onChange={(e) => setForm({ ...form, date: e.target.value })} />
              </Field>
            )}
            <div className="form-actions"><button type="submit" disabled={busy}>{busy ? 'Generating…' : 'Generate report'}</button></div>
          </div>
        </form>
        <ErrorBox message={error} />
      </Section>

      {report && (
        <Section title={`${report.title}, ${report.from} – ${report.until}`}
          actions={<>
            <button className="secondary" onClick={() => void download('CSV')}>CSV</button>
            <button className="secondary" onClick={() => void download('PDF')}>PDF</button>
            <button className="secondary" onClick={() => void download('JSON')}>JSON</button>
          </>}>
          <p className="muted">Generated {formatDate(report.generatedAt)} by {report.generatedBy}{report.detail === 'DETAILED' ? ' · contains personal data' : ' · without names'}.</p>
          <div className="tiles">
            {report.metrics.map((m) => (
              <div key={m.key} className="tile"><span className="tile-value">{m.value}</span><span className="tile-label">{m.label}</span></div>
            ))}
          </div>
          <div className="charts">
            {report.charts.map((c) => c.type === 'PIE'
              ? <PieChart key={c.key} title={c.title} slices={c.slices} />
              : <BarChart key={c.key} title={c.title} slices={c.slices} />)}
          </div>
          <div className="table-scroll">
            <table>
              <caption className="visually-hidden">{report.title}</caption>
              <thead><tr>{report.columns.map((c) => <th key={c.key} scope="col">{c.label}</th>)}</tr></thead>
              <tbody>
                {report.rows.map((row, i) => <tr key={i}>{row.map((cell, j) => <td key={j}>{cell}</td>)}</tr>)}
              </tbody>
            </table>
            {report.rows.length === 0 && <p className="muted">No rows for this period.</p>}
          </div>
        </Section>
      )}
    </>
  )
}
