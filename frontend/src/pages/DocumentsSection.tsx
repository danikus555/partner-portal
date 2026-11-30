import { useCallback, useEffect, useRef, useState, type FormEvent } from 'react'
import { api, describeError, unwrap, type Schemas } from '../api/client'
import { Field, formatDate, Section, StatusBadge } from '../components/ui'

const ACCEPT = '.pdf,.docx,.png,.jpg,.jpeg'
const MAX_BYTES = 10 * 1024 * 1024

const size = (bytes: number) => (bytes < 1024 * 1024 ? `${Math.ceil(bytes / 1024)} KB` : `${(bytes / 1024 / 1024).toFixed(1)} MB`)

/** Signed agreement documents, kept by the partner service until WebDesktop takes them over. */
export function DocumentsSection({ agreementId, canUpload, onError, download }: {
  agreementId: string
  canUpload: boolean
  onError: (message?: string) => void
  download: (path: string, fileName: string) => Promise<void>
}) {
  const [documents, setDocuments] = useState<Schemas['AgreementDocument'][]>([])
  const [description, setDescription] = useState('')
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
    setBusy(true)
    onError(undefined)
    try {
      const form = new FormData()
      form.append('file', file)
      if (description.trim()) form.append('description', description.trim())
      unwrap(await api.POST('/api/v1/agreements/{agreementId}/documents', {
        params: { path: { agreementId } },
        // multipart is built by the browser; the generated type only describes the fields
        body: form as unknown as { file: string; description?: string },
        bodySerializer: (body) => body as unknown as FormData,
      }))
      setDescription('')
      if (fileInput.current) fileInput.current.value = ''
      await load()
    } catch (err) {
      onError(describeError(err))
    } finally {
      setBusy(false)
    }
  }

  return (
    <Section title="Documents">
      <p className="muted">PDF, DOCX, PNG or JPEG up to 10 MB. Kept in the portal until the document system (WebDesktop) is connected, and deleted 6 months after the agreement ends.</p>
      {documents.length > 0 ? (
        <table>
          <thead><tr><th>File</th><th>Description</th><th>Size</th><th>Uploaded</th><th>Stored in</th></tr></thead>
          <tbody>
            {documents.map((d) => (
              <tr key={d.id}>
                <td>
                  <button type="button" className="link" onClick={() => download(`/api/v1/documents/${d.id}/content`, d.fileName).catch((e) => onError(describeError(e)))}>
                    {d.fileName}
                  </button>
                </td>
                <td>{d.description}</td>
                <td>{size(d.sizeBytes)}</td>
                <td>{d.uploadedBy}, {formatDate(d.uploadedAt)}</td>
                <td><StatusBadge status={d.archiveStatus === 'LOCAL' ? 'PORTAL' : 'WEBDESKTOP'} /></td>
              </tr>
            ))}
          </tbody>
        </table>
      ) : (
        <p className="muted">No documents yet.</p>
      )}
      {canUpload && (
        <form className="inline-form" onSubmit={upload}>
          <Field label="File"><input type="file" accept={ACCEPT} ref={fileInput} required /></Field>
          <Field label="Description (optional)"><input value={description} maxLength={500} onChange={(e) => setDescription(e.target.value)} /></Field>
          <button type="submit" disabled={busy}>{busy ? 'Uploading…' : 'Upload'}</button>
        </form>
      )}
    </Section>
  )
}
