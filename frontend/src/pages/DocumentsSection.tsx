import { useCallback, useEffect, useRef, useState, type FormEvent } from 'react'
import { api, describeError, downloadFile, unwrap, viewFile, type Schemas } from '../api/client'
import { Field, formatDate, Section, StatusBadge } from '../components/ui'
import { t } from '../i18n'

const ACCEPT = '.pdf,.docx,.png,.jpg,.jpeg'
const MAX_BYTES = 10 * 1024 * 1024

type Details = { description: string; link: string }
const EMPTY: Details = { description: '', link: '' }
type Register = Schemas['PortalSettings']['documentRegister']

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

const clean = (d: Details) => ({ description: d.description.trim() || undefined, link: d.link.trim() || undefined })

function DetailsFields({ value, onChange }: { value: Details; onChange: (d: Details) => void }) {
  return (
    <>
      <Field label={t('Description')} className="grow">
        <input value={value.description} maxLength={500} placeholder={t('e.g. Signed contract')} onChange={(e) => onChange({ ...value, description: e.target.value })} />
      </Field>
      <Field label={t('Link (URL)')} className="grow">
        <input type="url" value={value.link} maxLength={500} placeholder={t('https://…')} aria-invalid={!isWebLink(value.link)}
          onChange={(e) => onChange({ ...value, link: e.target.value })} />
      </Field>
    </>
  )
}

/**
 * Signed agreement documents. The file comes first; description and link can be filled in later.
 * "Send to <register>" hands a file to the document register (WebDesktop) once that is connected.
 */
export function DocumentsSection({ agreementId, canUpload, onError }: {
  agreementId: string
  canUpload: boolean
  onError: (message?: string) => void
}) {
  const [documents, setDocuments] = useState<Schemas['AgreementDocument'][]>([])
  const [register, setRegister] = useState<Register>()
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
    void api.GET('/api/v1/settings').then((r) => setRegister(r.data?.documentRegister)).catch(() => undefined)
  }, [load])

  async function run(action: () => Promise<unknown>) {
    onError(undefined)
    try {
      await action()
      await load()
    } catch (err) {
      onError(describeError(err))
    }
  }

  async function upload(e: FormEvent) {
    e.preventDefault()
    const file = fileInput.current?.files?.[0]
    if (!file) return onError(t('Choose a file first.'))
    if (file.size > MAX_BYTES) return onError(t('The file is larger than 10 MB.'))
    if (!isWebLink(details.link)) return onError(t('The link must be a full http(s) address.'))
    setBusy(true)
    await run(async () => {
      const form = new FormData()
      form.append('file', file)
      for (const [key, value] of Object.entries(clean(details))) if (value) form.append(key, value)
      unwrap(await api.POST('/api/v1/agreements/{agreementId}/documents', {
        params: { path: { agreementId } },
        // multipart is built by the browser; the generated type only describes the fields
        body: form as unknown as { file: string },
        bodySerializer: (body) => body as unknown as FormData,
      }))
      setDetails(EMPTY)
      if (fileInput.current) fileInput.current.value = ''
    })
    setBusy(false)
  }

  function saveDetails(e: FormEvent) {
    e.preventDefault()
    if (!editing) return
    if (!isWebLink(editing.details.link)) return onError(t('The link must be a full http(s) address.'))
    void run(async () => {
      unwrap(await api.PATCH('/api/v1/documents/{documentId}', { params: { path: { documentId: editing.id } }, body: clean(editing.details) }))
      setEditing(null)
    })
  }

  const send = (documentId: string) =>
    run(async () => unwrap(await api.POST('/api/v1/documents/{documentId}/send-to-register', { params: { path: { documentId } } })))

  const registerName = register?.name ?? 'document register'
  const columns = canUpload ? 6 : 5

  return (
    <Section title={t('Documents')}>
      {documents.length > 0 ? (
        <table>
          <thead><tr><th>{t('File')}</th><th>{t('Description')}</th><th>{t('Size')}</th><th>{t('Uploaded')}</th><th>{t('Kept in')}</th>{canUpload && <th><span className="visually-hidden">{t('Actions')}</span></th>}</tr></thead>
          <tbody>
            {documents.map((d) => editing?.id === d.id ? (
              <tr key={d.id}>
                <td colSpan={columns}>
                  <form className="form-row" onSubmit={saveDetails} aria-label={`Details of ${d.fileName}`}>
                    <Field label={t('File')}><span className="field-value">{d.fileName}</span></Field>
                    <DetailsFields value={editing.details} onChange={(details) => setEditing({ id: d.id, details })} />
                    <div className="form-actions">
                      <button type="submit">{t('Save')}</button>
                      <button type="button" className="secondary" onClick={() => setEditing(null)}>{t('Cancel')}</button>
                    </div>
                  </form>
                </td>
              </tr>
            ) : (
              <tr key={d.id}>
                <td>
                  <button type="button" className="link" title={t('Open to read (DOCX files are downloaded)')}
                    onClick={() => viewFile(`/api/v1/documents/${d.id}/content`, d.fileName, d.contentType).catch((e) => onError(describeError(e)))}>
                    {d.fileName}
                  </button>
                  {' '}
                  <button type="button" className="link small" aria-label={`Download ${d.fileName}`}
                    onClick={() => downloadFile(`/api/v1/documents/${d.id}/content`, d.fileName).catch((e) => onError(describeError(e)))}>
                    {t('Download')}
                  </button>
                </td>
                <td>
                  {d.description}
                  {d.link && <>{d.description && <br />}<a href={d.link} target="_blank" rel="noopener noreferrer">{t('Open link')}</a></>}
                </td>
                <td>{size(d.sizeBytes)}</td>
                <td>{d.uploadedBy}, {formatDate(d.uploadedAt)}</td>
                <td><StatusBadge status={d.archiveStatus === 'LOCAL' ? 'PORTAL' : registerName.toUpperCase()} /></td>
                {canUpload && (
                  <td className="row-actions">
                    <button type="button" className="secondary" onClick={() => setEditing({ id: d.id, details: { description: d.description ?? '', link: d.link ?? '' } })}>
                      {t('Edit')}
                    </button>
                    {d.archiveStatus === 'LOCAL' && (
                      <button type="button" className="secondary" disabled={!register?.connected} onClick={() => void send(d.id)}
                        title={register?.connected ? t('Send the file to {register}', { register: registerName }) : t('{register} is not connected yet', { register: registerName })}>
                        {t('Send to {register}', { register: registerName })}
                      </button>
                    )}
                  </td>
                )}
              </tr>
            ))}
          </tbody>
        </table>
      ) : (
        <p className="muted">{t('No documents yet.')}</p>
      )}
      {canUpload && (
        <form onSubmit={upload} aria-label={t('Add a document')}>
          <h3>{t('Add a document')}</h3>
          <div className="form-row">
            <Field label={t('File')} hint={t('PDF, DOCX, PNG or JPEG, up to 10 MB')}><input type="file" accept={ACCEPT} ref={fileInput} required /></Field>
            <DetailsFields value={details} onChange={setDetails} />
            <div className="form-actions"><button type="submit" disabled={busy}>{busy ? t('Uploading…') : t('Upload')}</button></div>
          </div>
        </form>
      )}
      <p className="muted">
        {t('Kept in the portal and deleted 6 months after the agreement ends.')}
        {register && !register.connected && <> {t('"Send to {register}" becomes available when {register} is connected.', { register: registerName })}</>}
      </p>
    </Section>
  )
}
