import { clearCsrf, csrfHeader, getCsrf, request } from '@/api/http'
import { isAuthIdentity, isNull, isUserProfile } from '@/api/payload'
import type { AuthIdentity, UserProfile } from '@/types/api'

export { getCsrf }

export async function register(
  account: string,
  password: string,
  confirmation: string,
): Promise<null> {
  try {
    const headers = await csrfHeader()
    return await request(
      '/auth/register',
      { method: 'POST', body: { account, password, confirmation }, headers },
      isNull,
    )
  } finally {
    clearCsrf()
  }
}

export async function login(account: string, password: string): Promise<AuthIdentity> {
  try {
    const headers = await csrfHeader()
    // 登录会轮换 CSRF 令牌，缓存必须失效；下一次写请求重新获取。
    return await request(
      '/auth/login',
      { method: 'POST', body: { account, password }, headers },
      isAuthIdentity,
    )
  } finally {
    clearCsrf()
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

/** GET /users/me/profile — {nickname,bio,phone} only. */
export function getProfile(): Promise<UserProfile> {
  return request('/users/me/profile', {}, isUserProfile)
}

/** POST /users/me/profile — strict JSON, only nickname, bio and phone. */
export async function updateProfile(body: {
  nickname: string
  bio: string | null
  phone: string | null
}): Promise<UserProfile> {
  const headers = await csrfHeader()
  return request('/users/me/profile', { method: 'POST', body, headers }, isUserProfile)
}

/** POST /users/me/password — strict JSON with `confirmation`. */
export async function changePassword(body: {
  oldPassword: string
  newPassword: string
  confirmation: string
}): Promise<null> {
  try {
    const headers = await csrfHeader()
    return await request('/users/me/password', { method: 'POST', body, headers }, isNull)
  } finally {
    // 改密成功后后端使当前会话失效，CSRF 与会话绑定，缓存必须清空。
    clearCsrf()
  }
}
