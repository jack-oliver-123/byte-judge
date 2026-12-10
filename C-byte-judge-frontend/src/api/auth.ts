import { clearCsrf, csrfHeader, getCsrf, request } from '@/api/http'
import { hasApiCode, ApiCode } from '@/lib/error-action'
import { isAuthIdentity, isNull, isUserProfile } from '@/api/payload'
import type { AuthIdentity, UserProfile } from '@/types/api'

export { getCsrf }

function isIdentityOrNull(value: unknown): value is AuthIdentity | null {
  return value === null || isAuthIdentity(value)
}

export async function login(account: string, password: string): Promise<AuthIdentity> {
  try {
    const headers = await csrfHeader()
    return await request(
      '/auth/login',
      { method: 'POST', body: { account, password }, headers },
      isAuthIdentity,
    )
  } finally {
    // 登录会轮换 CSRF 令牌，缓存必须失效；下一次写请求重新获取。
    clearCsrf()
  }
}

export async function register(
  account: string,
  password: string,
  confirmPassword: string,
): Promise<AuthIdentity> {
  try {
    const headers = await csrfHeader()
    const identity = await request(
      '/auth/register',
      { method: 'POST', body: { account, password, confirmPassword }, headers },
      isIdentityOrNull,
    )
    if (identity) return identity
  } finally {
    clearCsrf()
  }
  // 注册只建账户、不建立会话时，用同一凭据登录；若服务端注册即登录，
  // 登录返回 409（已登录），此时读取当前身份。
  try {
    return await login(account, password)
  } catch (error) {
    if (hasApiCode(error, ApiCode.Conflict)) return getMe()
    throw error
  }
}

export async function logout(): Promise<null> {
  try {
    const headers = await csrfHeader()
    return await request('/auth/logout', { method: 'POST', headers }, isNull)
  } finally {
    clearCsrf()
  }
}

export function getMe(): Promise<AuthIdentity> {
  return request('/users/me', {}, isAuthIdentity)
}

export function getProfile(): Promise<UserProfile> {
  return request('/users/me', {}, isUserProfile)
}

export async function updateProfile(body: {
  nickname: string
  bio: string | null
  phone: string | null
}): Promise<UserProfile> {
  const headers = await csrfHeader()
  return request('/users/me', { method: 'PATCH', body, headers }, isUserProfile)
}

export async function changePassword(body: {
  oldPassword: string
  newPassword: string
  confirmPassword: string
}): Promise<null> {
  const headers = await csrfHeader()
  return request('/me/password', { method: 'POST', body, headers }, isNull)
}
