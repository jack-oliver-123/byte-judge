import type { ApiEnvelope, CsrfToken } from '@/types/api'

let csrf: Promise<CsrfToken> | null = null

function isCsrfToken(value: unknown): value is CsrfToken {
  const token = value as Partial<CsrfToken> | null
  return (
    !!token &&
    typeof token === 'object' &&
    typeof token.headerName === 'string' &&
    typeof token.token === 'string'
  )
}

export async function csrfHeader(force = false): Promise<Record<string, string>> {
  const token = await getCsrf(force)
  return { [token.headerName]: token.token }
}

export async function getCsrf(force = false): Promise<CsrfToken> {
  if (force || !csrf) {
    const pending = request('/auth/csrf', {}, isCsrfToken).catch((error) => {
      if (csrf === pending) csrf = null
      throw error
    })
    csrf = pending
  }
  return csrf
}

export function clearCsrf() {
  csrf = null
}

export type WriteFailure =
  | { kind: 'csrf'; error: ApiError }
  | { kind: 'rejected'; error: ApiError }
  | { kind: 'unknown'; error: unknown }

export function writeFailure(error: unknown): WriteFailure {
  if (!(error instanceof ApiError) || error.code <= 0) return { kind: 'unknown', error }
  if (error.status === 403 && error.code === 40301) return { kind: 'csrf', error }
  if (error.status >= 400 && error.status < 500 && error.status !== 408 && error.status !== 429)
    return { kind: 'rejected', error }
  return { kind: 'unknown', error }
}

export class ApiError extends Error {
  constructor(
    readonly status: number,
    readonly code: number,
    readonly requestId: string | null,
    message: string,
    readonly data: unknown = null,
  ) {
    super(message)
    this.name = 'ApiError'
  }
}

export class InvalidPayloadError extends ApiError {
  constructor(status: number, requestId: string | null) {
    super(status, 0, requestId, '服务器响应格式异常，请稍后重试确认。')
  }
}

export function requestIdSuffix(requestId: string | null): string {
  return requestId ? ` 请求编号：${requestId}` : ''
}

interface RequestOptions {
  method?: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE'
  body?: unknown
  headers?: Record<string, string>
  signal?: AbortSignal
}

export async function request<T>(
  path: string,
  options: RequestOptions,
  validate: (value: unknown) => value is T,
): Promise<T> {
  const { body } = options
  const multipart = body instanceof FormData
  const response = await fetch(`/api/v1${path}`, {
    method: options.method ?? 'GET',
    credentials: 'include',
    cache: 'no-store',
    headers: {
      ...(body === undefined || multipart ? {} : { 'Content-Type': 'application/json' }),
      ...options.headers,
    },
    body: multipart ? body : JSON.stringify(body),
    signal: options.signal,
  })

  let payload: Partial<ApiEnvelope<unknown>> | null = null
  try {
    payload = (await response.json()) as Partial<ApiEnvelope<unknown>>
    if (
      !payload ||
      typeof payload !== 'object' ||
      !Number.isSafeInteger(payload.code) ||
      !('data' in payload) ||
      typeof payload.message !== 'string' ||
      typeof payload.requestId !== 'string'
    )
      throw new Error('Invalid API response')
  } catch {
    throw new ApiError(
      response.status,
      0,
      response.headers.get('X-Request-ID'),
      '服务器响应格式异常，请稍后重试确认。',
    )
  }

  if (!response.ok || payload.code !== 0) {
    if (response.status === 403 && payload.code === 40301) clearCsrf()
    throw new ApiError(
      response.status,
      payload.code ?? 0,
      payload.requestId ?? null,
      payload.message ?? '请求失败，请稍后重试。',
      payload.data,
    )
  }

  if (!validate(payload.data)) {
    throw new InvalidPayloadError(response.status, payload.requestId ?? null)
  }
  return payload.data
}
