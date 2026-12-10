import { describe, expect, it } from 'vitest'
import { ApiError, InvalidPayloadError } from '@/api/http'
import { validationStartFailure } from './validation-start'

function abortError(name: 'AbortError' | 'TimeoutError'): Error {
  const error = new Error('aborted')
  error.name = name
  return error
}

describe('validation start failure classification', () => {
  it('says the request never reached the server when no CSRF token was obtained', () => {
    const outcome = validationStartFailure(new Error('csrf unavailable'), false)
    expect(outcome.delivery).toBe('not-sent')
    expect(outcome.message).toContain('校验请求未送达')
    expect(outcome.message).not.toContain('结果未知')
  })

  it('reports a timeout as delivered but unknown, and never as delivered-and-failed', () => {
    const outcome = validationStartFailure(abortError('TimeoutError'), true)
    expect(outcome.delivery).toBe('sent-unknown')
    expect(outcome.cause).toBe('timeout')
    expect(outcome.message).toContain('已送达但结果未知')
    expect(outcome.message).toContain('不会自动重试')
  })

  it('reports a network failure as delivered but unknown', () => {
    const outcome = validationStartFailure(new TypeError('Failed to fetch'), true)
    expect(outcome).toMatchObject({ delivery: 'sent-unknown', cause: 'network' })
    expect(outcome.message).toContain('网络中断')
  })

  it('reports a malformed success envelope as delivered but unknown', () => {
    const outcome = validationStartFailure(new InvalidPayloadError(200, 'rid-1'), true)
    expect(outcome).toMatchObject({ delivery: 'sent-unknown', cause: 'malformed' })
    expect(outcome.message).toContain('响应格式异常')
  })

  it('reports a 5xx as delivered but unknown', () => {
    const outcome = validationStartFailure(new ApiError(500, 50000, 'rid-2', '内部错误'), true)
    expect(outcome).toMatchObject({ delivery: 'sent-unknown', cause: 'server' })
  })

  it('keeps a 4xx rejection as a rejection, not as an unknown result', () => {
    const outcome = validationStartFailure(new ApiError(400, 40000, 'rid-3', '缺少测试数据'), true)
    expect(outcome.delivery).toBe('rejected')
    expect(outcome.message).toBe('缺少测试数据')
  })

  it('treats 408 and 429 as unknown because the server may still be running the round', () => {
    expect(
      validationStartFailure(new ApiError(408, 0, null, 'timeout'), true).delivery,
    ).toBe('sent-unknown')
    expect(
      validationStartFailure(new ApiError(429, 42900, null, 'too many'), true).delivery,
    ).toBe('sent-unknown')
  })
})