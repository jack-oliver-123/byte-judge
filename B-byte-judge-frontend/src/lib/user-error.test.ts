import { describe, expect, it } from 'vitest'
import { ApiError, InvalidPayloadError } from '@/api/http'
import { statusActionFailureMessage, userListErrorMessage, userText } from './user-error'

describe('user list error text', () => {
  it.each([
    [401, 40100, '登录已失效，请重新登录。'],
    [403, 40300, '当前账号没有管理员权限。'],
    [403, 40301, '安全校验已失效，请重试。'],
    [404, 40400, '用户列表加载失败，请稍后重试。 请求编号：req-40400'],
    [503, 50300, '用户列表加载失败，请稍后重试。 请求编号：req-50300'],
  ])('maps status %i / code %i', (status, code, expected) => {
    const error = new ApiError(
      status,
      code,
      code === 40100 || code === 40300 || code === 40301 ? null : `req-${code}`,
      'server message',
    )
    expect(userListErrorMessage(error)).toBe(expected)
  })

  it('does not expose raw network errors', () => {
    expect(userListErrorMessage(new Error('connection lost'))).toBe(userText.listFailed)
  })
})

describe('status write error text', () => {
  it('asks for a manual retry after a CSRF rejection', () => {
    expect(statusActionFailureMessage(new ApiError(403, 40301, 'req', 'Invalid CSRF'))).toBe(
      '安全校验已失效，请重试。',
    )
  })

  it('keeps a confirmed rejection separate from a lost response', () => {
    expect(statusActionFailureMessage(new ApiError(404, 40400, 'req', '目标不存在'))).toBe(
      '目标不存在',
    )
    expect(statusActionFailureMessage(new Error('connection lost'))).toBe(
      '操作结果待确认，请刷新核对。',
    )
    expect(statusActionFailureMessage(new InvalidPayloadError(200, 'req'))).toBe(
      '操作结果待确认，请刷新核对。',
    )
    expect(statusActionFailureMessage(new ApiError(503, 50300, 'req', 'unavailable'))).toBe(
      '操作结果待确认，请刷新核对。',
    )
  })
})
