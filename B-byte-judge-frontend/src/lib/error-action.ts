import { ApiError } from '@/api/http'

export const ApiCode = {
  BadRequest: 40000,
  CaseLimit: 40001,
  CurrentPasswordMismatch: 40003,
  Unauthenticated: 40100,
  Forbidden: 40300,
  CsrfInvalid: 40301,
  NotFound: 40400,
  RevisionConflict: 40910,
  PayloadTooLarge: 41300,
} as const

export type ApiCode = (typeof ApiCode)[keyof typeof ApiCode]

export function hasApiCode<C extends ApiCode>(
  error: unknown,
  ...codes: C[]
): error is ApiError & { code: C } {
  return error instanceof ApiError && codes.some((code) => error.code === code)
}

const actions = {
  [ApiCode.BadRequest]: { kind: 'bad-request', message: '服务器拒绝了' },
  [ApiCode.CurrentPasswordMismatch]: {
    kind: 'current-password-mismatch',
    message: '当前密码不正确',
  },
  [ApiCode.CaseLimit]: {
    kind: 'case-limit',
    message: '样例与隐藏数据已满 20 组，仍可补齐已有组的另一侧。',
  },
  [ApiCode.Unauthenticated]: { kind: 'login-required', message: '登录已失效' },
  [ApiCode.Forbidden]: { kind: 'forbidden', message: '当前账号没有管理员权限' },
  [ApiCode.CsrfInvalid]: { kind: 'csrf', message: '安全校验已失效' },
  [ApiCode.NotFound]: { kind: 'not-found', message: '题目已不存在或不可编辑' },
  [ApiCode.RevisionConflict]: { kind: 'revision-conflict', message: '草稿已有新修订' },
  [ApiCode.PayloadTooLarge]: { kind: 'payload-too-large', message: '单个文件不得超过 1 MiB。' },
} as const satisfies Record<ApiCode, { kind: string; message: string }>

export type ErrorAction = (typeof actions)[ApiCode] | { kind: 'unknown'; message: string }

export function errorAction(error: unknown): ErrorAction {
  if (error instanceof ApiError && Object.hasOwn(actions, error.code)) {
    return actions[error.code as ApiCode]
  }
  return { kind: 'unknown', message: '请求未完成，请保留输入。' }
}
