import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { clearCsrf, InvalidPayloadError } from './http'
import { revealUserPhone, searchUsers, updateUserStatus } from './users'
import { buildUserQuery } from '@/lib/user-query'

const fetcher = vi.fn<typeof fetch>()
const userPage = {
  items: [
    {
      id: '100',
      account: 'student1',
      nickname: null,
      phoneMasked: '138****1234',
      status: 'NORMAL',
      createdAt: null,
      updatedAt: null,
    },
  ],
  total: 1,
  pageNum: 1,
  pageSize: 20,
}

function envelope(data: unknown, status = 200, code = 0) {
  return Response.json({ code, data, message: 'message', requestId: 'req-1' }, { status })
}

function csrf(token = 'token-1') {
  return envelope({ headerName: 'X-CSRF-TOKEN', token })
}

function history() {
  return fetcher.mock.calls.map(([path, options]) => `${options?.method ?? 'GET'} ${path}`)
}

function optionsAt(index: number): RequestInit | undefined {
  return fetcher.mock.calls[index]?.[1]
}

function csrfHeaderAt(index: number): string | undefined {
  const headers = optionsAt(index)?.headers as Record<string, string> | undefined
  return headers?.['X-CSRF-TOKEN']
}

beforeEach(() => {
  clearCsrf()
  fetcher.mockReset()
  vi.stubGlobal('fetch', fetcher)
})

afterEach(() => vi.unstubAllGlobals())

describe('user search endpoint', () => {
  it('carries CSRF and keeps the full phone in the JSON body only', async () => {
    fetcher.mockResolvedValueOnce(csrf()).mockResolvedValueOnce(envelope(userPage))
    const query = buildUserQuery(
      { phone: ' 13800138000 ', status: 'NORMAL' },
      { pageNum: 1, pageSize: 10 },
    )

    await expect(searchUsers(query)).resolves.toEqual(userPage)

    expect(history()).toEqual(['GET /api/v1/auth/csrf', 'POST /api/v1/admin/users/search'])
    expect(JSON.parse(String(optionsAt(1)?.body))).toEqual({
      phone: '13800138000',
      status: 'NORMAL',
      pageNum: 1,
      pageSize: 10,
    })
    expect(csrfHeaderAt(1)).toBe('token-1')
    expect(fetcher.mock.calls[1]?.[0]).toBe('/api/v1/admin/users/search')
  })

  it('rejects a bad envelope without replaying the search', async () => {
    fetcher
      .mockResolvedValueOnce(csrf())
      .mockResolvedValueOnce(envelope({ ...userPage, items: [{ ...userPage.items[0], id: 100 }] }))

    await expect(
      searchUsers(buildUserQuery({}, { pageNum: 1, pageSize: 20 })),
    ).rejects.toBeInstanceOf(InvalidPayloadError)
    expect(fetcher).toHaveBeenCalledTimes(2)
  })
})

describe('user write endpoints', () => {
  it('reveals a phone with a reason and CSRF', async () => {
    fetcher
      .mockResolvedValueOnce(csrf())
      .mockResolvedValueOnce(envelope({ id: '100', phone: '13800138000' }))

    await expect(revealUserPhone('100', '核对报名信息')).resolves.toEqual({
      id: '100',
      phone: '13800138000',
    })
    expect(history()).toEqual(['GET /api/v1/auth/csrf', 'POST /api/v1/admin/users/100/phone'])
    expect(JSON.parse(String(optionsAt(1)?.body))).toEqual({ reason: '核对报名信息' })
    expect(csrfHeaderAt(1)).toBe('token-1')
  })

  it('writes status with PUT and validates the receipt', async () => {
    fetcher
      .mockResolvedValueOnce(csrf())
      .mockResolvedValueOnce(envelope({ id: '100', status: 'DISABLED' }))

    await expect(updateUserStatus('100', 'DISABLED')).resolves.toEqual({
      id: '100',
      status: 'DISABLED',
    })
    expect(history()).toEqual(['GET /api/v1/auth/csrf', 'PUT /api/v1/admin/users/100/status'])
    expect(JSON.parse(String(optionsAt(1)?.body))).toEqual({ status: 'DISABLED' })
  })

  it('rejects a malformed status receipt', async () => {
    fetcher
      .mockResolvedValueOnce(csrf())
      .mockResolvedValueOnce(envelope({ id: 100, status: 'DISABLED' }))

    await expect(updateUserStatus('100', 'DISABLED')).rejects.toBeInstanceOf(InvalidPayloadError)
    expect(fetcher).toHaveBeenCalledTimes(2)
  })

  it('refreshes CSRF after 40301 without replaying the write', async () => {
    fetcher
      .mockResolvedValueOnce(csrf('old-token'))
      .mockResolvedValueOnce(envelope(null, 403, 40301))
      .mockResolvedValueOnce(csrf('new-token'))
      .mockResolvedValueOnce(envelope({ id: '100', status: 'NORMAL' }))

    await expect(updateUserStatus('100', 'DISABLED')).rejects.toMatchObject({ code: 40301 })
    expect(fetcher).toHaveBeenCalledTimes(2)

    await expect(updateUserStatus('100', 'NORMAL')).resolves.toEqual({
      id: '100',
      status: 'NORMAL',
    })
    expect(history()).toEqual([
      'GET /api/v1/auth/csrf',
      'PUT /api/v1/admin/users/100/status',
      'GET /api/v1/auth/csrf',
      'PUT /api/v1/admin/users/100/status',
    ])
    expect(csrfHeaderAt(3)).toBe('new-token')
  })

  it('does not replay a write whose response was lost', async () => {
    fetcher.mockResolvedValueOnce(csrf()).mockRejectedValueOnce(new Error('connection lost'))

    await expect(updateUserStatus('100', 'DISABLED')).rejects.toThrow('connection lost')
    expect(history()).toEqual(['GET /api/v1/auth/csrf', 'PUT /api/v1/admin/users/100/status'])
  })
})
