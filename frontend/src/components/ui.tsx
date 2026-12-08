import type { ReactNode } from 'react'
import { t } from '../i18n'

export function StatusBadge({ status }: { status: string }) {
  return <span className={`badge badge-${status.toLowerCase()}`}>{t(status.replaceAll('_', ' '))}</span>
}

export function ErrorBox({ message }: { message?: string }) {
  if (!message) return null
  return (
    <div className="error" role="alert">
      {message}
    </div>
  )
}

export function Field({ label, children, hint, className }: { label: string; children: ReactNode; hint?: string; className?: string }) {
  return (
    <label className={className ? `field ${className}` : 'field'}>
      <span>{label}</span>
      {children}
      {hint && <small>{hint}</small>}
    </label>
  )
}

export function Section({ title, children, actions }: { title: string; children: ReactNode; actions?: ReactNode }) {
  return (
    <section className="card">
      <header className="card-header">
        <h2>{title}</h2>
        <div className="actions">{actions}</div>
      </header>
      {children}
    </section>
  )
}

/** Dates and times are shown in Tallinn time, whatever the browser's zone. */
export const formatDate = (iso?: string) => (iso ? new Date(iso).toLocaleString('et-EE', { timeZone: 'Europe/Tallinn' }) : '')
