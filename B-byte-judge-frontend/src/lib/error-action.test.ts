import { describe, expect, it } from 'vitest'
import { ApiError, InvalidPayloadError } from '@/api/http'
import { ApiCode, errorAction, hasApiCode } from './error-action'

describe('errorAction', () => {
  it.each([
    [40100, 'login-required', '登录已失效'],
    [40300, 'forbidden', '当前账号没有管理员权限'],
    [40301, 'csrf', '安全校验已失效'],
    [40400, 'not-found', '题目已不存在或不可编辑'],
    [40910, 'revision-conflict', '草稿已有新修订'],
    [40000, 'bad-request', '服务器拒绝了'],
    [40003, 'current-password-mismatch', '当前密码不正确'],
    [40001, 'case-limit', '样例与隐藏数据已满 20 组，仍可补齐已有组的另一侧。'],
    [41300, 'payload-too-large', '单个文件不得超过 1 MiB。'],
  ])('maps API code %i to %s', (code, kind, message) => {
    expect(errorAction(new ApiError(400, code, 'request-1', 'server message'))).toEqual({
      kind,
      message,
    })
  })

  it.each([new Error('network'), new InvalidPayloadError(200, null), { code: 40100 }])(
    'keeps unknown errors separate: %j',
    (error) => {
      expect(errorAction(error)).toEqual({ kind: 'unknown', message: '请求未完成，请保留输入。' })
      expect(hasApiCode(error, ApiCode.Unauthenticated)).toBe(false)
    },
  )
})
