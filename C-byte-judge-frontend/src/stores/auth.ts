import { defineStore } from 'pinia'
import { ref } from 'vue'
import * as authApi from '@/api/auth'
import * as messagesApi from '@/api/messages'
import { clearDrafts } from '@/lib/draft-cache'
import type { AuthIdentity } from '@/types/api'

export const useAuthStore = defineStore('auth', () => {
  const identity = ref<AuthIdentity | null>(null)
  const ready = ref(false)
  const unreadCount = ref<number | null>(null)
  let generation = 0

  async function refreshUnreadCount(): Promise<void> {
    if (!identity.value) return
    try {
      const count = await messagesApi.getUnreadCount()
      unreadCount.value = count.unreadCount
    } catch {
      unreadCount.value = null
    }
  }

  async function restore(): Promise<boolean> {
    const current = ++generation
    try {
      const me = await authApi.getMe()
      if (current !== generation) return false
      identity.value = me
      await refreshUnreadCount()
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
    await refreshUnreadCount()
    return me
  }

  async function logout(): Promise<void> {
    const current = ++generation
    const owner = identity.value?.userId
    try {
      await authApi.logout()
    } finally {
      if (owner) clearDrafts((scope) => scope.owner === owner)
      unreadCount.value = null
      if (current === generation) {
        identity.value = null
        ready.value = true
      }
    }
  }

  function requireLoginError(): void {
    identity.value = null
    unreadCount.value = null
    ready.value = true
  }

  return {
    identity,
    ready,
    unreadCount,
    refreshUnreadCount,
    restore,
    login,
    logout,
    requireLoginError,
  }
})
