import { afterEach, describe, expect, it, vi } from 'vitest'
import { clearCsrf } from './http'
import { getMe, login } from './auth'

function envelope(data: unknown) {
  return {
    code: 0,
    data,
    message: 'ok',
    requestId: 'request-1',
    serverTime: '2026-12-10T00:00:00.000Z',
  }
}

const identity = {
  userId: '1',
  account: 'admin',
  role: 'admin',
  nickname: '管理员',
  bio: '后端工程师',
  phoneMasked: '138****8000',
}

function mockFetch() {
  clearCsrf()
  const fetchMock = vi.fn(async (input: string | URL | Request) => {
    const path = String(input)
    const data = path.endsWith('/auth/csrf')
      ? { headerName: 'X-CSRF-Token', token: 'token-1' }
      : identity
    return new Response(JSON.stringify(envelope(data)), {
      status: 200,
      headers: { 'Content-Type': 'application/json' },
    })
  })
  vi.stubGlobal('fetch', fetchMock)
}

describe('auth identity', () => {
  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('accepts expanded login identity', async () => {
    mockFetch()
    await expect(login('admin', 'password')).resolves.toEqual(identity)
  })

  it('accepts expanded restored identity', async () => {
    mockFetch()
    await expect(getMe()).resolves.toMatchObject({ userId: '1', bio: '后端工程师' })
  })
})
