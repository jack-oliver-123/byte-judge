import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { ApiError, clearCsrf, csrfHeader, getCsrf, request } from '@/api/http'

function envelope<T>(data: T, code = 0): Record<string, unknown> {
  return { code, data, message: 'ok', requestId: 'req-1', serverTime: '2026-01-01T00:00:00Z' }
}

const isUnknown = (_value: unknown): _value is unknown => true

describe('request<T>', () => {
  beforeEach(() => {
    clearCsrf()
    vi.stubGlobal('fetch', vi.fn())
  })
  afterEach(() => vi.unstubAllGlobals())

  it('returns validated data on a successful envelope', async () => {
    vi.mocked(fetch).mockResolvedValue(new Response(JSON.stringify(envelope(1)), { status: 200 }))
    const isNumber = (value: unknown): value is number => typeof value === 'number'
    await expect(request('/test', {}, isNumber)).resolves.toBe(1)
  })

  it('throws ApiError with code and requestId for business errors', async () => {
    vi.mocked(fetch).mockResolvedValue(
      new Response(JSON.stringify(envelope(null, 40100)), { status: 401 }),
    )
    await expect(request('/test', {}, isUnknown)).rejects.toMatchObject({
      status: 401,
      code: 40100,
      requestId: 'req-1',
    })
  })

  it('throws code 0 for a malformed envelope', async () => {
    vi.mocked(fetch).mockResolvedValue(new Response('<html>bad gateway</html>', { status: 502 }))
    await expect(request('/test', {}, isUnknown)).rejects.toMatchObject({ code: 0, status: 502 })
  })

  it('sends credentials, JSON content type and CSRF header on writes', async () => {
    const fetchMock = vi.mocked(fetch)
    fetchMock
      .mockResolvedValueOnce(
        new Response(JSON.stringify(envelope({ headerName: 'X-CSRF', token: 'abc' }))),
      )
      .mockResolvedValueOnce(new Response(JSON.stringify(envelope(null))))

    const headers = await csrfHeader()
    expect(headers).toEqual({ 'X-CSRF': 'abc' })
    await request('/write', { method: 'POST', body: { x: 1 }, headers }, isUnknown)

    const call = fetchMock.mock.calls[1]!
    const init = call[1] as RequestInit
    expect(init.credentials).toBe('include')
    expect((init.headers as Record<string, string>)['Content-Type']).toBe('application/json')
    expect((init.headers as Record<string, string>)['X-CSRF']).toBe('abc')
  })

  it('single-flights the CSRF fetch and clears on 40301', async () => {
    let resolveCsrf!: (response: Response) => void
    vi.mocked(fetch).mockImplementationOnce(
      () => new Promise<Response>((resolve) => (resolveCsrf = resolve)),
    )
    const first = getCsrf()
    const second = getCsrf()
    expect(vi.mocked(fetch)).toHaveBeenCalledTimes(1)
    resolveCsrf(new Response(JSON.stringify(envelope({ headerName: 'X-CSRF', token: 't' }))))
    await expect(Promise.all([first, second])).resolves.toEqual([
      { headerName: 'X-CSRF', token: 't' },
      { headerName: 'X-CSRF', token: 't' },
    ])

    vi.mocked(fetch).mockResolvedValueOnce(
      new Response(JSON.stringify(envelope(null, 40301)), { status: 403 }),
    )
    await expect(
      request('/write', { method: 'POST', body: {}, headers: await csrfHeader() }, isUnknown),
    ).rejects.toBeInstanceOf(ApiError)
    clearCsrf()
    vi.mocked(fetch).mockResolvedValueOnce(
      new Response(JSON.stringify(envelope({ headerName: 'X-CSRF', token: 'new' }))),
    )
    expect(await csrfHeader()).toEqual({ 'X-CSRF': 'new' })
  })
})
