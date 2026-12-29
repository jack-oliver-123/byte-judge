import { ApiError } from '@/api/http'

// 错误码取自 byte-judge-commons/common-core/.../ApiError.java（包含 40003
// CURRENT_PASSWORD_MISMATCH）。后端如新增业务码，按该枚举同步，不猜测。
export const ApiCode = {
  BadRequest: 40000,
  CurrentPasswordMismatch: 40003,
  Unauthenticated: 40100,
  BadCredentials: 40101,
  Forbidden: 40300,
  CsrfInvalid: 40301,
  AccountDisabled: 40302,
  NotFound: 40400,
  Conflict: 40900,
  AccountConflict: 40901,
  VersionConflict: 40910,
  RateLimited: 42900,
  RegisterRateLimited: 42901,
} as const

export type ApiCode = (typeof ApiCode)[keyof typeof ApiCode]

export function hasApiCode<C extends ApiCode>(
  error: unknown,
  ...codes: C[]
): error is ApiError & { code: C } {
  return error instanceof ApiError && codes.some((code) => error.code === code)
}

const actions = {
  [ApiCode.BadRequest]: { kind: 'bad-request', message: '请求内容不符合要求，请检查后重试。' },
  [ApiCode.CurrentPasswordMismatch]: {
    kind: 'current-password-mismatch',
    message: '当前密码不正确，请核对后重试。',
  },
  [ApiCode.Unauthenticated]: { kind: 'login-required', message: '登录已失效，请重新登录。' },
  [ApiCode.BadCredentials]: { kind: 'bad-credentials', message: '账号或密码错误。' },
  [ApiCode.Forbidden]: { kind: 'forbidden', message: '当前账号无权执行该操作。' },
  [ApiCode.CsrfInvalid]: { kind: 'csrf', message: '安全校验已失效，请刷新页面后重试。' },
  [ApiCode.AccountDisabled]: { kind: 'account-disabled', message: '账号不可登录。' },
  [ApiCode.NotFound]: { kind: 'not-found', message: '内容不存在或不可访问。' },
  [ApiCode.Conflict]: { kind: 'conflict', message: '操作冲突，请刷新后重试。' },
  [ApiCode.AccountConflict]: { kind: 'account-conflict', message: '该账户已被注册，请更换账户或直接登录。' },
  [ApiCode.VersionConflict]: {
    kind: 'version-conflict',
    message: '题目内容已更新，请刷新后重新提交。',
  },
  [ApiCode.RateLimited]: { kind: 'rate-limited', message: '尝试过于频繁，请稍后再试。' },
  [ApiCode.RegisterRateLimited]: {
    kind: 'register-rate-limited',
    message: '注册尝试过于频繁，请稍后再试。',
  },
} as const satisfies Record<ApiCode, { kind: string; message: string }>

export type ErrorAction =
  | { kind: string; message: string }
  | { kind: 'unknown'; message: string }

export function errorAction(error: unknown): ErrorAction {
  if (error instanceof ApiError && Object.hasOwn(actions, error.code)) {
    // 429 的服务端消息带可重试时间，优先展示。
    if (
      (error.code === ApiCode.RateLimited || error.code === ApiCode.RegisterRateLimited) &&
      error.message
    ) {
      return { kind: error.code === ApiCode.RegisterRateLimited ? 'register-rate-limited' : 'rate-limited', message: error.message }
    }
    return actions[error.code as ApiCode]
  }
  return { kind: 'unknown', message: '请求未完成，请保留输入后重试。' }
}
