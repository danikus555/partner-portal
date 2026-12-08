import createClient, { type Middleware } from 'openapi-fetch'
import type { components, paths } from './schema'
import type { components as accountComponents, paths as accountPaths } from './account-schema'
import { config } from '../config'

export type Schemas = components['schemas']
export type AccountSchemas = accountComponents['schemas']

let tokenProvider: () => string | undefined = () => undefined

/** The auth layer registers how to get the current access token. Tokens stay in memory only. */
export function setTokenProvider(provider: () => string | undefined) {
  tokenProvider = provider
}

const auth: Middleware = {
  onRequest({ request }) {
    const token = tokenProvider()
    if (token) request.headers.set('Authorization', `Bearer ${token}`)
    return request
  },
}

/** Typed client for the partner service, generated from api/partner-service.yaml (API first). */
export const api = createClient<paths>({
  baseUrl: config.apiBaseUrl || window.location.origin,
  fetch: (request) => globalThis.fetch(request),
})
api.use(auth)

/** Typed client for the account service (api/account-service.yaml); nginx routes /api/v1/accounts and /provisioning to it. */
export const accountApi = createClient<accountPaths>({
  baseUrl: config.apiBaseUrl || window.location.origin,
  fetch: (request) => globalThis.fetch(request),
})
accountApi.use(auth)

/** Downloads a protected file with the bearer token and hands it to the browser. */
async function fetchFile(path: string, body?: unknown): Promise<Blob> {
  const token = tokenProvider()
  const headers: Record<string, string> = token ? { Authorization: `Bearer ${token}` } : {}
  if (body !== undefined) headers['Content-Type'] = 'application/json'
  const response = await globalThis.fetch(new URL(path, config.apiBaseUrl || window.location.origin), {
    method: body === undefined ? 'GET' : 'POST',
    headers,
    body: body === undefined ? undefined : JSON.stringify(body),
  })
  if (!response.ok) throw new ApiError(response.status)
  return response.blob()
}

/** Downloads a file; with [body] the request is a POST with that JSON body (parameters stay out of the URL). */
export async function downloadFile(path: string, fileName: string, body?: unknown) {
  const url = URL.createObjectURL(await fetchFile(path, body))
  const link = document.createElement('a')
  link.href = url
  link.download = fileName
  link.click()
  URL.revokeObjectURL(url)
}

/** Types a browser shows by itself; anything else (DOCX) is downloaded. */
const VIEWABLE = new Set(['application/pdf', 'image/png', 'image/jpeg'])

/** Opens a PDF or image in a new tab to read it; other files are downloaded. */
export async function viewFile(path: string, fileName: string, contentType: string) {
  if (!VIEWABLE.has(contentType)) return downloadFile(path, fileName)
  // open the tab before the download, otherwise the browser treats it as a pop-up
  const tab = window.open('', '_blank')
  try {
    const blob = await fetchFile(path)
    const url = URL.createObjectURL(new Blob([blob], { type: contentType }))
    if (tab) tab.location.href = url
    else window.location.href = url
    setTimeout(() => URL.revokeObjectURL(url), 60_000)
  } catch (e) {
    tab?.close()
    throw e
  }
}

export class ApiError extends Error {
  constructor(
    public status: number,
    public problem?: Schemas['Problem'],
  ) {
    super(problem?.detail ?? problem?.title ?? `Request failed (${status})`)
  }
}

/** Unwraps an openapi-fetch result or throws ApiError with the RFC 9457 problem. */
export function unwrap<T>(result: { data?: T; error?: unknown; response: Response }): T {
  if (result.error !== undefined || !result.response.ok) {
    throw new ApiError(result.response.status, result.error as Schemas['Problem'] | undefined)
  }
  return result.data as T
}

export function describeError(e: unknown): string {
  if (e instanceof ApiError) {
    const fields = e.problem?.errors?.map((f) => `${f.field}: ${f.message}`).join('; ')
    return fields ? `${e.message} (${fields})` : e.message
  }
  return 'Something went wrong. Please try again.'
}
