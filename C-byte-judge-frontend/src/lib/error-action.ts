import { ApiError } from '@/api/http'

// 只使用已冻结的错误码（docs/backend/auth-api.md 与 docs/04 §12.1）。
// 后端并行实现中的用户侧接口如新增业务码，由协调会话确认后再加入，不在这里猜测。
export const ApiCode = {
  BadRequest: 40000,
  Unauthenticated: 40100,
  BadCredentials: 40101,
  Forbidden: 40300,
  CsrfInvalid: 40301,
  AccountDisabled: 40302,
  NotFound: 40400,
  Conflict: 40900,
  RateLimited: 42900,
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
  [ApiCode.Unauthenticated]: { kind: 'login-required', message: '登录已失效，请重新登录。' },
  [ApiCode.BadCredentials]: { kind: 'bad-credentials', message: '账号或密码错误。' },
  [ApiCode.Forbidden]: { kind: 'forbidden', message: '当前账号无权执行该操作。' },
  [ApiCode.CsrfInvalid]: { kind: 'csrf', message: '安全校验已失效，请刷新页面后重试。' },
  [ApiCode.AccountDisabled]: { kind: 'account-disabled', message: '账号不可登录。' },
  [ApiCode.NotFound]: { kind: 'not-found', message: '内容不存在或不可访问。' },
  [ApiCode.Conflict]: { kind: 'conflict', message: '操作冲突，请刷新后重试。' },
  [ApiCode.RateLimited]: { kind: 'rate-limited', message: '尝试过于频繁，请稍后再试。' },
} as const satisfies Record<ApiCode, { kind: string; message: string }>

export type ErrorAction =
  | { kind: string; message: string }
  | { kind: 'unknown'; message: string }

export function errorAction(error: unknown): ErrorAction {
  if (error instanceof ApiError && Object.hasOwn(actions, error.code)) {
    // 429 的服务端消息带可重试时间，优先展示。
    if (error.code === ApiCode.RateLimited && error.message) {
      return { kind: 'rate-limited', message: error.message }
    }
    return actions[error.code as ApiCode]
  }
  return { kind: 'unknown', message: '请求未完成，请保留输入后重试。' }
}
