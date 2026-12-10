import { describe, expect, it } from 'vitest'
import { isTerminal, newRequestKey } from '@/lib/poll'
import { ApiError } from '@/api/http'
import { ApiCode, errorAction, hasApiCode } from '@/lib/error-action'

describe('polling terminal detection (FR-08)', () => {
  it('continues on active states and stops on terminal states or verdicts', () => {
    expect(isTerminal('WAITING', null)).toBe(false)
    expect(isTerminal('RUNNING', null)).toBe(false)
    expect(isTerminal('FINISHED', null)).toBe(true)
    expect(isTerminal('FAILED', null)).toBe(true)
    expect(isTerminal('RUNNING', 'AC')).toBe(false) // active state keeps polling despite old verdict
    expect(isTerminal('FINISHED', 'SE')).toBe(true)
    expect(isTerminal('UNKNOWN', null)).toBe(true) // unknown state must not poll forever
  })
})

describe('request keys', () => {
  it('generates a URL-safe 32-character key', () => {
    const key = newRequestKey()
    expect(key).toMatch(/^[A-Za-z0-9_-]{16,64}$/)
  })
})

describe('error mapping', () => {
  it('maps frozen codes without inventing new ones', () => {
    const unauth = new ApiError(401, ApiCode.Unauthenticated, 'r', '登录已失效')
    expect(errorAction(unauth).kind).toBe('login-required')
    expect(hasApiCode(unauth, ApiCode.Unauthenticated)).toBe(true)
    expect(hasApiCode(unauth, ApiCode.NotFound)).toBe(false)
    expect(errorAction(new ApiError(404, ApiCode.NotFound, 'r', '无')).kind).toBe('not-found')
    expect(errorAction(new ApiError(401, ApiCode.BadCredentials, 'r', '错')).kind).toBe(
      'bad-credentials',
    )
    expect(errorAction(new ApiError(403, ApiCode.AccountDisabled, 'r', '禁用')).kind).toBe(
      'account-disabled',
    )
    expect(errorAction(new ApiError(400, ApiCode.CurrentPasswordMismatch, 'r', '错')).message).toBe(
      '当前密码不正确，请核对后重试。',
    )
    expect(errorAction(new ApiError(409, ApiCode.VersionConflict, 'r', '冲突')).kind).toBe(
      'version-conflict',
    )
  })

  it('uses the service message for rate limiting', () => {
    const limited = new ApiError(429, ApiCode.RateLimited, 'r', '请 10 秒后重试')
    expect(errorAction(limited).message).toBe('请 10 秒后重试')
  })
})
