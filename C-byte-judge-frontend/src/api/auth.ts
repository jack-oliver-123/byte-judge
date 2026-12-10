import { clearCsrf, csrfHeader, getCsrf, InvalidPayloadError, request } from '@/api/http'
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

function profileFromIdentity(identity: AuthIdentity, fallback: Partial<UserProfile>): UserProfile {
  return {
    ...identity,
    nickname: fallback.nickname ?? null,
    bio: fallback.bio ?? null,
    phone: fallback.phone ?? null,
  }
}

// 认证契约的 GET /users/me 只保证三个身份字段；用户侧扩展资料缺失时退回身份视图，
// 不把“没有扩展字段”当成错误，也不把失败当成空资料。
export async function getProfile(): Promise<UserProfile> {
  try {
    return await request('/users/me', {}, isUserProfile)
  } catch (error) {
    if (!(error instanceof InvalidPayloadError)) throw error
    return profileFromIdentity(await getMe(), {})
  }
}

export async function updateProfile(body: {
  nickname: string
  bio: string | null
  phone: string | null
}): Promise<UserProfile> {
  const headers = await csrfHeader()
  try {
    return await request('/users/me', { method: 'PATCH', body, headers }, isUserProfile)
  } catch (error) {
    if (!(error instanceof InvalidPayloadError)) throw error
    return profileFromIdentity(await getMe(), body)
  }
}

export async function changePassword(body: {
  oldPassword: string
  newPassword: string
  confirmPassword: string
}): Promise<null> {
  const headers = await csrfHeader()
  return request('/me/password', { method: 'POST', body, headers }, isNull)
}
