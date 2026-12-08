import { clearCsrf, csrfHeader, getCsrf, request } from '@/api/http'
import type { AuthIdentity } from '@/types/api'

export { getCsrf }

function isAuthIdentity(value: unknown): value is AuthIdentity {
  const identity = value as Partial<AuthIdentity> | null
  return (
    !!identity &&
    typeof identity === 'object' &&
    typeof identity.userId === 'string' &&
    typeof identity.account === 'string' &&
    (identity.role === 'admin' || identity.role === 'user')
  )
}

function isLogoutResult(value: unknown): value is null {
  return value === null
}

export async function login(account: string, password: string): Promise<AuthIdentity> {
  try {
    const identity = await request(
      '/auth/login',
      { method: 'POST', body: { account, password }, headers: await csrfHeader() },
      isAuthIdentity,
    )
    clearCsrf()
    return identity
  } catch (error) {
    clearCsrf()
    throw error
  }
}

export function getMe(): Promise<AuthIdentity> {
  return request('/users/me', {}, isAuthIdentity)
}

export function getAdminMe(): Promise<AuthIdentity> {
  return request('/admin/users/me', {}, isAuthIdentity)
}

export async function logout(): Promise<void> {
  try {
    await request('/auth/logout', { method: 'POST', headers: await csrfHeader() }, isLogoutResult)
  } finally {
    clearCsrf()
  }
}
