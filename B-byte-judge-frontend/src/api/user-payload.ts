import { isFullPhone, isMaskedPhone, isUserStatus } from '@/lib/user-fields'
import type { AdminUserItem, PhoneRevealResult, UserPage, UserStatusReceipt } from '@/types/api'

function isObject(value: unknown): value is Record<string, unknown> {
  return !!value && typeof value === 'object' && !Array.isArray(value)
}

function isDecimalId(value: unknown): value is string {
  return typeof value === 'string' && /^\d+$/.test(value)
}

function isNullableTimestamp(value: unknown): value is string | null {
  return value === null || typeof value === 'string'
}

function isNonNegativeInt(value: unknown): value is number {
  return typeof value === 'number' && Number.isSafeInteger(value) && value >= 0
}

function isPositiveInt(value: unknown): value is number {
  return typeof value === 'number' && Number.isSafeInteger(value) && value > 0
}

// 列表与详情都不得携带完整手机号：出现 phone 字段即视为回执越界。
export function isAdminUser(value: unknown): value is AdminUserItem {
  if (!isObject(value) || 'phone' in value) return false
  return (
    isDecimalId(value.id) &&
    typeof value.account === 'string' &&
    value.account.length > 0 &&
    (value.nickname === null || typeof value.nickname === 'string') &&
    isMaskedPhone(value.phoneMasked) &&
    isUserStatus(value.status) &&
    isNullableTimestamp(value.createdAt) &&
    isNullableTimestamp(value.updatedAt)
  )
}

export const isAdminUserDetail = isAdminUser

export function isUserPage(value: unknown): value is UserPage {
  if (!isObject(value)) return false
  return (
    Array.isArray(value.items) &&
    value.items.every(isAdminUser) &&
    isNonNegativeInt(value.total) &&
    isPositiveInt(value.pageNum) &&
    isPositiveInt(value.pageSize)
  )
}

export function isPhoneReveal(value: unknown): value is PhoneRevealResult {
  if (!isObject(value)) return false
  return isDecimalId(value.id) && (value.phone === null || isFullPhone(value.phone))
}

export function isUserStatusReceipt(value: unknown): value is UserStatusReceipt {
  if (!isObject(value) || 'phone' in value) return false
  return isDecimalId(value.id) && isUserStatus(value.status)
}
