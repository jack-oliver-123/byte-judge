import { defineStore } from 'pinia'
import { ref } from 'vue'
import * as authApi from '@/api/auth'
import { clearDrafts } from '@/lib/draft-cache'
import type { AuthIdentity } from '@/types/api'

export const useAuthStore = defineStore('auth', () => {
  const identity = ref<AuthIdentity | null>(null)
  const ready = ref(false)
  let generation = 0

  async function restore(): Promise<boolean> {
    const current = ++generation
    try {
      const me = await authApi.getMe()
      if (current !== generation) return false
      identity.value = me
      return true
    } catch {
      if (current === generation) identity.value = null
      return false
    } finally {
      if (current === generation) ready.value = true
    }
  }

  async function login(account: string, password: string): Promise<AuthIdentity> {
    const current = ++generation
    const me = await authApi.login(account, password)
    if (current !== generation) throw new Error('登录状态已变化，请重新登录。')
    clearDrafts((scope) => scope.owner !== me.userId && scope.owner !== 'guest')
    identity.value = me
    ready.value = true
    return me
  }

  async function register(
    account: string,
    password: string,
    confirmPassword: string,
  ): Promise<AuthIdentity> {
    const current = ++generation
    const me = await authApi.register(account, password, confirmPassword)
    if (current !== generation) throw new Error('登录状态已变化，请重新登录。')
    identity.value = me
    ready.value = true
    return me
  }

  async function logout(): Promise<void> {
    const current = ++generation
    const owner = identity.value?.userId
    try {
      await authApi.logout()
    } finally {
      if (owner) clearDrafts((scope) => scope.owner === owner)
      if (current === generation) {
        identity.value = null
        ready.value = true
      }
    }
  }

  function requireLoginError(): void {
    identity.value = null
    ready.value = true
  }

  return { identity, ready, restore, login, register, logout, requireLoginError }
})
