import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { register } from '@/api/auth'
import { clearCsrf } from '@/api/http'
import { ApiError } from '@/api/http'
import { errorAction } from '@/lib/error-action'

function envelope<T>(data: T, code = 0): Record<string, unknown> {
  return { code, data, message: 'ok', requestId: 'r', serverTime: '2026-01-01T00:00:00Z' }
}

describe('public registration contract', () => {
  beforeEach(() => {
    clearCsrf()
    vi.stubGlobal('fetch', vi.fn())
  })
  afterEach(() => vi.unstubAllGlobals())

  it('POST /auth/register sends exactly account, password, confirmation with CSRF and no session', async () => {
    vi.mocked(fetch)
      .mockResolvedValueOnce(
        new Response(JSON.stringify(envelope({ headerName: 'X-CSRF', token: 't' }))),
      )
      .mockResolvedValueOnce(new Response(JSON.stringify(envelope(null))))

    await expect(register('New_User', 'reg-test-secret-01', 'reg-test-secret-01')).resolves.toBeNull()
    expect(vi.mocked(fetch).mock.calls[1]![0]).toBe('/api/v1/auth/register')
    const init = vi.mocked(fetch).mock.calls[1]![1] as RequestInit
    expect(init.method).toBe('POST')
    expect((init.headers as Record<string, string>)['X-CSRF']).toBe('t')
    expect(JSON.parse(String(init.body))).toEqual({
      account: 'New_User',
      password: 'reg-test-secret-01',
      confirmation: 'reg-test-secret-01',
    })
  })

  it('surfaces account conflict and registration rate limit with retry-after message', () => {
    expect(errorAction(new ApiError(409, 40901, 'r', 'Account already exists'))).toMatchObject({
      kind: 'account-conflict',
    })
    expect(
      errorAction(new ApiError(429, 42901, 'r', 'Please retry in 30 seconds')),
    ).toEqual({
      kind: 'register-rate-limited',
      message: 'Please retry in 30 seconds',
    })
  })
})
