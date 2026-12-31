import { csrfHeader, request } from '@/api/http'
import { isMessageItem, isMessagePage, isNull, isUnreadCount, queryString } from '@/api/payload'
import type { MessageItem, MessagePage, MessageQuery, UnreadCount } from '@/types/api'

export function getMessages(query: MessageQuery): Promise<MessagePage> {
  return request('/me/messages' + queryString(query), {}, isMessagePage)
}

export function getUnreadCount(): Promise<UnreadCount> {
  return request('/me/messages/unread-count', {}, isUnreadCount)
}

export function getMessage(id: string): Promise<MessageItem> {
  return request('/me/messages/' + encodeURIComponent(id), {}, isMessageItem)
}

export async function markMessageRead(id: string): Promise<MessageItem> {
  const headers = await csrfHeader()
  return request(
    '/me/messages/' + encodeURIComponent(id) + '/read',
    { method: 'POST', headers },
    isMessageItem,
  )
}

export async function deleteMessage(id: string): Promise<null> {
  const headers = await csrfHeader()
  return request('/me/messages/' + encodeURIComponent(id), { method: 'DELETE', headers }, isNull)
}
