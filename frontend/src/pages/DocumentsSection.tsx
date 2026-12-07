import { useCallback, useEffect, useRef, useState, type FormEvent } from 'react'
import { api, describeError, unwrap, type Schemas } from '../api/client'
import { Field, formatDate, Section, StatusBadge } from '../components/ui'

const ACCEPT = '.pdf,.docx,.png,.jpg,.jpeg'
const MAX_BYTES = 10 * 1024 * 1024

type Details = { description: string; webDesktopName: string; webDesktopUrl: string }
const EMPTY: Details = { description: '', webDesktopName: '', webDesktopUrl: '' }

const size = (bytes: number) => (bytes < 1024 * 1024 ? `${Math.ceil(bytes / 1024)} KB` : `${(bytes / 1024 / 1024).toFixed(1)} MB`)

/** Same rule as the backend: empty, or a full http(s) link. */
export function isWebLink(value: string): boolean {
  if (!value.trim()) return true
  try {
    const url = new URL(value.trim())
    return (url.protocol === 'http:' || url.protocol === 'https:') && url.hostname !== ''
  } catch {
    return false
  }
}

function DetailsFields({ value, onChange }: { value: Details; onChange: (d: Details) => void }) {
  return (
    <>
      <Field label="Description (optional)">
        <input value={value.description} maxLength={500} onChange={(e) => onChange({ ...value, description: e.target.value })} />
      </Field>
      <Field label="WebDesktop name (optional)" hint="Can be added later">
        <input value={value.webDesktopName} maxLength={200} onChange={(e) => onChange({ ...value, webDesktopName: e.target.value })} />
      </Field>
      <Field label="WebDesktop link (optional)" hint="https://…">
        <input type="url" value={value.webDesktopUrl} maxLength={500} aria-invalid={!isWebLink(value.webDesktopUrl)}
          onChange={(e) => onChange({ ...value, webDesktopUrl: e.target.value })} />
      </Field>
    </>
  )
}

/**
 * Signed agreement documents, kept by the partner service until WebDesktop takes them over.
 * The file comes first; description and WebDesktop name and link can be filled in later.
 */
export function DocumentsSection({ agreementId, canUpload, onError, download }: {
  agreementId: string
  canUpload: boolean
  onError: (message?: string) => void
  download: (path: string, fileName: string) => Promise<void>
}) {
  const [documents, setDocuments] = useState<Schemas['AgreementDocument'][]>([])
  const [details, setDetails] = useState<Details>(EMPTY)
  const [editing, setEditing] = useState<{ id: string; details: Details } | null>(null)
  const [busy, setBusy] = useState(false)
  const fileInput = useRef<HTMLInputElement>(null)

  const load = useCallback(async () => {
    try {
      setDocuments(unwrap(await api.GET('/api/v1/agreements/{agreementId}/documents', { params: { path: { agreementId } } })))
    } catch (e) {
      onError(describeError(e))
    }
  }, [agreementId, onError])

  useEffect(() => {
    void load()
  }, [load])

  async function upload(e: FormEvent) {
    e.preventDefault()
    const file = fileInput.current?.files?.[0]
    if (!file) return onError('Choose a file first.')
    if (file.size > MAX_BYTES) return onError('The file is larger than 10 MB.')
    if (!isWebLink(details.webDesktopUrl)) return onError('The WebDesktop link must be a full http(s) link.')
    setBusy(true)
    onError(undefined)
    try {
      const form = new FormData()
      form.append('file', file)
      for (const [key, value] of Object.entries(details)) if (value.trim()) form.append(key, value.trim())
      unwrap(await api.POST('/api/v1/agreements/{agreementId}/documents', {
        params: { path: { agreementId } },
        // multipart is built by the browser; the generated type only describes the fields
        body: form as unknown as { file: string },
        bodySerializer: (body) => body as unknown as FormData,
      }))
      setDetails(EMPTY)
      if (fileInput.current) fileInput.current.value = ''
      await load()
    } catch (err) {
      onError(describeError(err))
    } finally {
      setBusy(false)
    }
  }

  async function saveDetails(e: FormEvent) {
    e.preventDefault()
    if (!editing) return
    if (!isWebLink(editing.details.webDesktopUrl)) return onError('The WebDesktop link must be a full http(s) link.')
    onError(undefined)
    try {
      const d = editing.details
      unwrap(await api.PATCH('/api/v1/documents/{documentId}', {
        params: { path: { documentId: editing.id } },
        body: { description: d.description.trim() || undefined, webDesktopName: d.webDesktopName.trim() || undefined, webDesktopUrl: d.webDesktopUrl.trim() || undefined },
      }))
      setEditing(null)
      await load()
    } catch (err) {
      onError(describeError(err))
    }
  }

  return (
    <Section title="Documents">
      {documents.length > 0 ? (
        <table>
          <thead><tr><th>File</th><th>Description</th><th>WebDesktop</th><th>Size</th><th>Uploaded</th><th>Stored in</th>{canUpload && <th><span className="visually-hidden">Actions</span></th>}</tr></thead>
          <tbody>
            {documents.map((d) => editing?.id === d.id ? (
              <tr key={d.id}>
                <td colSpan={canUpload ? 7 : 6}>
                  <form className="inline-form" onSubmit={saveDetails} aria-label={`Details of ${d.fileName}`}>
                    <strong>{d.fileName}</strong>
                    <DetailsFields value={editing.details} onChange={(details) => setEditing({ id: d.id, details })} />
                    <button type="submit">Save</button>
                    <button type="button" className="secondary" onClick={() => setEditing(null)}>Cancel</button>
                  </form>
                </td>
              </tr>
            ) : (
              <tr key={d.id}>
                <td>
                  <button type="button" className="link" title="Open or download"
                    onClick={() => download(`/api/v1/documents/${d.id}/content`, d.fileName).catch((e) => onError(describeError(e)))}>
                    {d.fileName}
                  </button>
                </td>
                <td>{d.description}</td>
                <td>
                  {d.webDesktopUrl
                    ? <a href={d.webDesktopUrl} target="_blank" rel="noopener noreferrer">{d.webDesktopName ?? 'Open in WebDesktop'}</a>
                    : (d.webDesktopName ?? <span className="muted">Not yet</span>)}
                </td>
                <td>{size(d.sizeBytes)}</td>
                <td>{d.uploadedBy}, {formatDate(d.uploadedAt)}</td>
                <td><StatusBadge status={d.archiveStatus === 'LOCAL' ? 'PORTAL' : 'WEBDESKTOP'} /></td>
                {canUpload && (
                  <td>
                    <button type="button" className="secondary" onClick={() => setEditing({
                      id: d.id,
                      details: { description: d.description ?? '', webDesktopName: d.webDesktopName ?? '', webDesktopUrl: d.webDesktopUrl ?? '' },
                    })}>Edit details</button>
                  </td>
                )}
              </tr>
            ))}
          </tbody>
        </table>
      ) : (
        <p className="muted">No documents yet.</p>
      )}
      {canUpload && (
        <form onSubmit={upload}>
          <h3>Add a document</h3>
          <p className="muted">1. Choose the file (PDF, DOCX, PNG or JPEG, up to 10 MB). 2. Add a description and the WebDesktop name and link now, or later with "Edit details".</p>
          <div className="inline-form">
            <Field label="File"><input type="file" accept={ACCEPT} ref={fileInput} required /></Field>
            <DetailsFields value={details} onChange={setDetails} />
            <button type="submit" disabled={busy}>{busy ? 'Uploading…' : 'Upload'}</button>
          </div>
        </form>
      )}
      <p className="muted">Kept in the portal until WebDesktop is connected, and deleted 6 months after the agreement ends.</p>
    </Section>
  )
}
