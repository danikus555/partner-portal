import createClient, { type Middleware } from 'openapi-fetch'
import type { components, paths } from './schema'
import { config } from '../config'

export type Schemas = components['schemas']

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

/** Typed client generated from api/openapi.yaml (API first). */
export const api = createClient<paths>({
  baseUrl: config.apiBaseUrl || window.location.origin,
  fetch: (request) => globalThis.fetch(request),
})
api.use(auth)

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
