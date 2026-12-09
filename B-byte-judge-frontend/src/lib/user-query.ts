import { isUserStatus } from '@/lib/user-fields'
import type { UserStatus } from '@/types/api'

export interface UserFilters {
  id: string
  phone: string
  nickname: string
  accountKeyword: string
  status: UserStatus | '' | 'ALL'
}

export interface UserQuery {
  id?: string
  phone?: string
  nickname?: string
  accountKeyword?: string
  status?: UserStatus
  pageNum: number
  pageSize: number
}

export interface UserPageParams {
  pageNum: number
  pageSize: number
}

const pageSizes = [10, 20, 50] as const

// 仅去掉首尾空白：不剥离空格、前缀 + 或 86，查询值原样交给后端归一化。
export function normalizePhoneQuery(value: string): string {
  return value.trim()
}

function trimmed(value: string | undefined): string {
  return typeof value === 'string' ? value.trim() : ''
}

export function buildUserQuery(filters: Partial<UserFilters>, page: UserPageParams): UserQuery {
  const query: UserQuery = { pageNum: page.pageNum, pageSize: page.pageSize }
  const id = trimmed(filters.id)
  const phone = normalizePhoneQuery(filters.phone ?? '')
  const nickname = trimmed(filters.nickname)
  const accountKeyword = trimmed(filters.accountKeyword)
  if (id) query.id = id
  if (phone) query.phone = phone
  if (nickname) query.nickname = nickname
  if (accountKeyword) query.accountKeyword = accountKeyword
  if (isUserStatus(filters.status)) query.status = filters.status
  return query
}

export function hasUserConditions(filters: Partial<UserFilters>): boolean {
  return Boolean(
    trimmed(filters.id) ||
    normalizePhoneQuery(filters.phone ?? '') ||
    trimmed(filters.nickname) ||
    trimmed(filters.accountKeyword) ||
    isUserStatus(filters.status),
  )
}

export function clampPage(pageNum: number, pageSize: number, total?: number): UserPageParams {
  const safePageNum = Number.isSafeInteger(pageNum) && pageNum > 0 ? pageNum : 1
  const safePageSize = pageSizes.includes(pageSize as (typeof pageSizes)[number]) ? pageSize : 20
  if (typeof total === 'number' && Number.isSafeInteger(total) && total >= 0) {
    const lastPage = Math.max(1, Math.ceil(total / safePageSize))
    return { pageNum: Math.min(safePageNum, lastPage), pageSize: safePageSize }
  }
  return { pageNum: safePageNum, pageSize: safePageSize }
}
