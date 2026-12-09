import { csrfHeader, request } from '@/api/http'
import {
  isAdminUserDetail,
  isPhoneReveal,
  isUserPage,
  isUserStatusReceipt,
} from '@/api/user-payload'
import type { UserQuery } from '@/lib/user-query'
import type {
  AdminUserItem,
  PhoneRevealResult,
  UserPage,
  UserStatus,
  UserStatusReceipt,
} from '@/types/api'

// POST /search 也走用户服务的 CSRF 保护；条件只放在 JSON body，不进入 URL。
export async function searchUsers(query: UserQuery, signal?: AbortSignal): Promise<UserPage> {
  const headers = await csrfHeader()
  return request(
    '/admin/users/search',
    { method: 'POST', body: query, headers, signal },
    isUserPage,
  )
}

export function getAdminUser(id: string, signal?: AbortSignal): Promise<AdminUserItem> {
  return request(`/admin/users/${encodeURIComponent(id)}`, { signal }, isAdminUserDetail)
}

export async function revealUserPhone(
  id: string,
  reason: string,
  signal?: AbortSignal,
): Promise<PhoneRevealResult> {
  const headers = await csrfHeader()
  return request(
    `/admin/users/${encodeURIComponent(id)}/phone`,
    { method: 'POST', body: { reason }, headers, signal },
    isPhoneReveal,
  )
}

export async function updateUserStatus(
  id: string,
  status: UserStatus,
  signal?: AbortSignal,
): Promise<UserStatusReceipt> {
  const headers = await csrfHeader()
  return request(
    `/admin/users/${encodeURIComponent(id)}/status`,
    { method: 'PUT', body: { status }, headers, signal },
    isUserStatusReceipt,
  )
}
