import { ApiError, InvalidPayloadError } from '@/api/http'

/**
 * 发起校验是同步长请求：服务端要跑完全部测试点才回答，最长可能数分钟。
 * 因此「没送达」和「送达了但不知道结果」必须分开说，否则管理员会重复发起第二轮校验。
 */
export type ValidationStartDelivery = 'not-sent' | 'rejected' | 'sent-unknown'

export type ValidationStartCause = 'csrf' | 'payload' | 'server' | 'timeout' | 'network' | 'malformed'

export interface ValidationStartFailure {
  delivery: ValidationStartDelivery
  cause: ValidationStartCause
  message: string
}

function isAbort(error: unknown, name: string): boolean {
  return !!error && typeof error === 'object' && (error as { name?: unknown }).name === name
}

const sentUnknown = {
  timeout:
    '校验请求已送达但结果未知：等待响应超时，无法判断服务器是否已受理本轮校验。系统不会自动重试，请重新读取校验状态确认。',
  network:
    '校验请求已送达但结果未知：网络中断或响应丢失，无法判断服务器是否已受理本轮校验。系统不会自动重试，请重新读取校验状态确认。',
  server:
    '校验请求已送达但结果未知：服务器没有返回结果。系统不会自动重试，请重新读取校验状态确认本轮校验是否已受理。',
  malformed:
    '校验请求已送达但结果未知：服务器响应格式异常，无法确认本轮校验是否已受理。系统不会自动重试，请重新读取校验状态确认。',
} as const

/**
 * @param sent 是否已经把请求发出去（拿到安全凭据并调用了 POST）。凭据都没拿到时，
 *             服务器一定没有收到请求，不能提示「结果未知」。
 */
export function validationStartFailure(error: unknown, sent: boolean): ValidationStartFailure {
  if (!sent)
    return {
      delivery: 'not-sent',
      cause: 'csrf',
      message: '校验请求未送达：未能获取安全凭据，本次没有向服务器发出校验请求。请稍后手动再次发起。',
    }
  if (error instanceof InvalidPayloadError)
    return { delivery: 'sent-unknown', cause: 'malformed', message: sentUnknown.malformed }
  if (error instanceof ApiError) {
    // 4xx（408/429 除外）说明服务器收到并明确拒绝了，不存在「结果未知」。
    if (error.status >= 400 && error.status < 500 && error.status !== 408 && error.status !== 429)
      return { delivery: 'rejected', cause: 'payload', message: error.message }
    return { delivery: 'sent-unknown', cause: 'server', message: sentUnknown.server }
  }
  if (isAbort(error, 'TimeoutError'))
    return { delivery: 'sent-unknown', cause: 'timeout', message: sentUnknown.timeout }
  if (isAbort(error, 'AbortError'))
    return { delivery: 'sent-unknown', cause: 'timeout', message: sentUnknown.timeout }
  return { delivery: 'sent-unknown', cause: 'network', message: sentUnknown.network }
}
