import { beforeEach, describe, expect, it, vi } from 'vitest'
import { ApiError, csrfHeader } from '@/api/http'
import * as messagesApi from '@/api/messages'

function envelope(data: unknown, code = 0) {
  return { code, data, message: code ? 'error' : 'ok', requestId: 'req-1', serverTime: 'now' }
}

describe('messages API', () => {
  beforeEach(() => {
    vi.restoreAllMocks()
  })

  it('queries the protected list with status and standard paging', async () => {
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockResolvedValue(
      new Response(
        JSON.stringify(
          envelope({
            items: [
              {
                id: '11',
                contestId: '7',
                eventType: 'REGISTERED',
                title: '报名成功',
                summary: '你已成功报名。',
                createdAt: '2026-12-31T10:00:00Z',
                readAt: null,
                targetPath: '/contests/7',
              },
            ],
            total: 1,
            pageNum: 1,
            pageSize: 20,
          }),
        ),
      ),
    )
    const result = await messagesApi.getMessages({ status: 'UNREAD', pageNum: 1, pageSize: 20 })
    expect(result.total).toBe(1)
    expect(result.items[0]?.id).toBe('11')
    expect(fetchMock.mock.calls[0]?.[0]).toBe(
      '/api/v1/me/messages?status=UNREAD&pageNum=1&pageSize=20',
    )
  })

  it('sends CSRF for read and delete and reports business errors', async () => {
    const fetchMock = vi
      .spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(
        new Response(JSON.stringify(envelope({ headerName: 'X-CSRF', token: 'abc' }))),
      )
      .mockResolvedValueOnce(
        new Response(
          JSON.stringify(
            envelope({
              id: '11',
              contestId: '7',
              eventType: 'REGISTERED',
              title: '报名成功',
              summary: '你已成功报名。',
              createdAt: '2026-12-31T10:00:00Z',
              readAt: '2026-12-31T11:00:00Z',
              targetPath: '/contests/7',
            }),
          ),
        ),
      )
      .mockResolvedValueOnce(new Response(JSON.stringify(envelope(null, 40400)), { status: 404 }))
    await csrfHeader()
    const read = await messagesApi.markMessageRead('11')
    expect(read.readAt).toBe('2026-12-31T11:00:00Z')
    expect(fetchMock.mock.calls[1]?.[0]).toBe('/api/v1/me/messages/11/read')
    const headers = fetchMock.mock.calls[1]?.[1]?.headers as Record<string, string> | undefined
    expect(headers?.['X-CSRF']).toBe('abc')
    await expect(messagesApi.deleteMessage('11')).rejects.toBeInstanceOf(ApiError)
    expect(fetchMock.mock.calls[2]?.[1]?.method).toBe('DELETE')
  })
})
