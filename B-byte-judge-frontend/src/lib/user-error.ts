import { ApiError, requestIdSuffix, writeFailure } from '@/api/http'
import { ApiCode } from '@/lib/error-action'

export const userText = {
  empty: '还没有普通用户',
  noResult: '没有找到匹配的用户',
  clearFilters: '清除筛选',
  login: '登录已失效，请重新登录。',
  forbidden: '当前账号没有管理员权限。',
  csrf: '安全校验已失效，请重试。',
  listFailed: '用户列表加载失败，请稍后重试。',
  detailFailed: '用户详情加载失败，请稍后重试。',
  revealFailed: '手机号揭示失败，请稍后重试。',
  pending: '操作结果待确认，请刷新核对。',
  alreadyCurrent: '已是当前状态',
  disabled: '用户已禁用',
  restored: '用户已恢复',
  auditNotice: '查看行为会记入审计日志',
} as const

// 列表/详情/揭示的失败文案：401、403、40301 使用固定文案，其余带请求编号。
export function userActionErrorMessage(error: unknown, fallback: string): string {
  if (error instanceof ApiError) {
    if (error.code === ApiCode.Unauthenticated || error.status === 401) return userText.login
    if (error.code === ApiCode.CsrfInvalid) return userText.csrf
    if (error.code === ApiCode.Forbidden || error.status === 403) return userText.forbidden
    return `${fallback}${requestIdSuffix(error.requestId)}`
  }
  return fallback
}

export function userListErrorMessage(error: unknown): string {
  return userActionErrorMessage(error, userText.listFailed)
}

// 状态写入：服务端回执已确认，40301 更新 CSRF 后只提示人工重试；丢响应不自动重放。
export function statusActionFailureMessage(error: unknown): string {
  const failure = writeFailure(error)
  if (failure.kind === 'csrf') return userText.csrf
  if (failure.kind === 'rejected') return failure.error.message || '操作失败，请稍后重试。'
  return userText.pending
}
