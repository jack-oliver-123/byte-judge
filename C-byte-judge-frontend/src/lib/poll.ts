import { ApiError, requestIdSuffix } from '@/api/http'
import type { Verdict } from '@/types/api'

export const POLL_INTERVAL_MS = 3000
export const POLL_TIMEOUT_MS = 15000

const ACTIVE_STATUSES = new Set([
  'QUEUED',
  'PENDING',
  'WAITING',
  'RUNNING',
  'COMPILING',
  'JUDGING',
  'REJUDGING',
])

const FINAL_STATUSES = new Set(['FINISHED', 'FAILED', 'COMPLETED', 'DONE'])

// 活动状态继续轮询；出现终态或已有判定时停止。未知状态按终态处理，避免无限轮询。
export function isTerminal(status: string, verdict: Verdict | null): boolean {
  if (ACTIVE_STATUSES.has(status)) return false
  if (FINAL_STATUSES.has(status)) return true
  return verdict !== null || !ACTIVE_STATUSES.has(status)
}

export function withTimeout(
  parent: AbortSignal | undefined,
  ms: number,
): { signal: AbortSignal; cancel: () => void } {
  const controller = new AbortController()
  const onAbort = () => controller.abort()
  if (parent) {
    if (parent.aborted) controller.abort()
    else parent.addEventListener('abort', onAbort, { once: true })
  }
  const timer = setTimeout(() => controller.abort(), ms)
  return {
    signal: controller.signal,
    cancel: () => {
      clearTimeout(timer)
      if (parent) parent.removeEventListener('abort', onAbort)
    },
  }
}

// SE 是平台故障，不能引导用户把它当成算法错误改代码（FR-08）。
export function seMessage(id: string, requestId: string | null): string {
  return `评测平台发生故障（SE），这不是你的代码错误。请保留提交编号 ${id} 稍后查看。${requestIdSuffix(requestId)}`
}

export function errorMessage(error: unknown): string {
  if (error instanceof ApiError) return error.message + requestIdSuffix(error.requestId)
  return error instanceof Error ? error.message : '请求失败，请稍后重试。'
}

// 提交/RUN 的 requestKey：16～64 位 [A-Za-z0-9_-]，用于服务端幂等。
export function newRequestKey(): string {
  const uuid = globalThis.crypto?.randomUUID?.()
  if (uuid) return uuid.replaceAll('-', '')
  let random = ''
  for (let i = 0; i < 32; i++) random += Math.floor(Math.random() * 36).toString(36)
  return random
}
