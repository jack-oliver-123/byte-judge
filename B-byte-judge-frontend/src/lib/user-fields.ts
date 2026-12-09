import type { UserStatus } from '@/types/api'

export const userStatuses = ['NORMAL', 'DISABLED'] as const

export function isUserStatus(value: unknown): value is UserStatus {
  return typeof value === 'string' && (userStatuses as readonly string[]).includes(value)
}

export function userStatusLabel(status: UserStatus): string {
  return status === 'NORMAL' ? '正常' : '已禁用'
}

// 掩码只保留至多前 3 位、后 4 位，中间连续以 * 代替，且至少遮一位。
const maskedPhonePattern = /^\+?[0-9]{0,3}[*]+[0-9]{0,4}$/
const fullPhonePattern = /^\+?[0-9]{7,15}$/

export function isMaskedPhone(value: unknown): value is string | null {
  if (value === null) return true
  if (typeof value !== 'string' || value.length < 7 || !maskedPhonePattern.test(value)) return false
  const rest = value.startsWith('+') ? value.slice(1) : value
  const leadingDigits = /^[0-9]*/.exec(rest)?.[0] ?? ''
  return !value.startsWith('+') || leadingDigits.length > 0
}

export function isFullPhone(value: unknown): value is string {
  return typeof value === 'string' && fullPhonePattern.test(value)
}

export function displayMaskedPhone(value: string | null | undefined): string {
  return typeof value === 'string' && isMaskedPhone(value) ? value : '—'
}

export const maxRevealReasonLength = 100

export function normalizeRevealReason(value: string): string {
  return value.trim()
}

export type RevealReasonIssue = 'empty' | 'too-long' | null

export function revealReasonIssue(value: string): RevealReasonIssue {
  const reason = normalizeRevealReason(value)
  if (!reason) return 'empty'
  return Array.from(reason).length > maxRevealReasonLength ? 'too-long' : null
}
