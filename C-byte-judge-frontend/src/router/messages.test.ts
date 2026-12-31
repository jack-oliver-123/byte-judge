import { createPinia, setActivePinia } from 'pinia'
import { expect, it, vi } from 'vitest'
import { useAuthStore } from '@/stores/auth'
import router from './index'

vi.mock('@/api/auth', () => ({ getMe: vi.fn().mockResolvedValue(null) }))
vi.mock('@/api/messages', () => ({ getUnreadCount: vi.fn().mockResolvedValue({ unreadCount: 0 }) }))

it('游客访问我的消息先登录，保留原返回位置', async () => {
  setActivePinia(createPinia())
  useAuthStore().ready = true
  await router.push('/messages')
  expect(router.currentRoute.value.fullPath).toBe('/login?redirect=/messages')
}, 15000)
