export type CameraStatus = 'STOPPED' | 'CONNECTING' | 'LIVE' | 'RECONNECTING'

export interface Camera {
  id: string
  name: string
  source: string
  protocol: string
  running: boolean
  status: CameraStatus
  detail: string | null
  attempt: number
  reconnects: number
  since: string
  nextRetryAt: string | null
  video: {
    bitrateKbps: number
    viewers: number
    codec: string | null
    width: number | null
    height: number | null
  } | null
}

export interface Session {
  username: string | null
  canManage: boolean
}

export interface Playback {
  whepUrl: string
  hlsUrl: string
  token: string
  expiresAt: string
}

export class ApiError extends Error {
  readonly status: number
  readonly field?: string
  /** Name of the camera that already shows this stream. */
  readonly duplicateOf?: string

  constructor(message: string, status: number, details?: { field?: string; duplicateOf?: string }) {
    super(message)
    this.status = status
    this.field = details?.field
    this.duplicateOf = details?.duplicateOf
  }
}

/** Server clock minus browser clock, so that countdowns are right on a badly set computer. */
let clockOffset = 0

export const serverNow = () => Date.now() + clockOffset

function csrfToken() {
  const match = document.cookie.match(/(?:^|; )XSRF-TOKEN=([^;]*)/)
  return match ? decodeURIComponent(match[1]) : ''
}

async function request<T>(method: string, path: string, body?: unknown, signal?: AbortSignal): Promise<T> {
  const headers: Record<string, string> = { Accept: 'application/json' }
  if (method !== 'GET') {
    headers['X-XSRF-TOKEN'] = csrfToken()
  }
  if (body !== undefined && !(body instanceof URLSearchParams)) {
    headers['Content-Type'] = 'application/json'
  }
  let response: Response
  try {
    response = await fetch(path, {
      method,
      headers,
      body: body === undefined || body instanceof URLSearchParams ? body : JSON.stringify(body),
      signal: signal ? AbortSignal.any([signal, AbortSignal.timeout(15_000)]) : AbortSignal.timeout(15_000),
    })
  } catch {
    signal?.throwIfAborted()
    throw new ApiError('The server is not reachable.', 0)
  }
  const date = response.headers.get('Date')
  if (date) {
    clockOffset = Date.parse(date) - Date.now()
  }
  if (!response.ok) {
    const problem = await response.json().catch(() => null)
    const fallback = response.status >= 500 ? 'The server is not reachable.' : 'The request was refused.'
    throw new ApiError(problem?.detail ?? fallback, response.status, problem ?? undefined)
  }
  const text = await response.text()
  return (text ? JSON.parse(text) : undefined) as T
}

export const api = {
  session: () => request<Session>('GET', '/api/session'),
  signIn: (username: string, password: string) =>
    request<void>('POST', '/api/login', new URLSearchParams({ username, password })),
  signOut: () => request<void>('POST', '/api/logout'),
  cameras: (signal?: AbortSignal) => request<Camera[]>('GET', '/api/cameras', undefined, signal),
  addCamera: (name: string, url: string, allowDuplicate: boolean) =>
    request<Camera>('POST', '/api/cameras', { name, url, allowDuplicate }),
  start: (id: string) => request<Camera>('POST', `/api/cameras/${id}/start`),
  stop: (id: string) => request<Camera>('POST', `/api/cameras/${id}/stop`),
  remove: (id: string) => request<void>('DELETE', `/api/cameras/${id}`),
  playback: (id: string, signal: AbortSignal) =>
    request<Playback>('POST', `/api/cameras/${id}/playback`, undefined, signal),
}
