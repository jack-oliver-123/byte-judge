import { describe, expect, it } from 'vitest'
import {
  isAdminUser,
  isAdminUserDetail,
  isPhoneReveal,
  isUserPage,
  isUserStatusReceipt,
} from './user-payload'

const user = {
  id: '100',
  account: 'student1',
  nickname: '小林',
  phoneMasked: '138****1234',
  status: 'NORMAL',
  createdAt: '2026-12-09T02:00:00Z',
  updatedAt: '2026-12-09T02:00:00Z',
}
const page = { items: [user], total: 1, pageNum: 1, pageSize: 20 }

describe('user list and detail payloads', () => {
  it('accepts the documented list item and detail shape', () => {
    expect(isAdminUser(user)).toBe(true)
    expect(isAdminUserDetail({ ...user, nickname: null, phoneMasked: null })).toBe(true)
    expect(isUserPage(page)).toBe(true)
    expect(isUserPage({ items: [], total: 0, pageNum: 1, pageSize: 10 })).toBe(true)
  })

  it.each([
    { id: 100 },
    { id: '100.0' },
    { nickname: 123 },
    { phoneMasked: '13800138000' },
    { status: 'ADMIN' },
    { createdAt: undefined },
    { phone: '13800138000' },
    { phone: null },
  ])('rejects an unusable item: %j', (overrides) => {
    expect(isAdminUser({ ...user, ...overrides })).toBe(false)
  })

  it('rejects an invalid detail instead of falling back to the list', () => {
    expect(isAdminUserDetail(null)).toBe(false)
    expect(isAdminUserDetail({ ...user, phone: '13800138000' })).toBe(false)
  })
})

describe('user page envelope', () => {
  it.each([
    { total: undefined },
    { pageNum: undefined },
    { pageSize: undefined },
    { total: -1 },
    { pageNum: 0 },
    { items: 'none' },
    { items: [{ ...user, id: 100 }] },
  ])('rejects a malformed envelope: %j', (overrides) => {
    expect(isUserPage({ ...page, ...overrides })).toBe(false)
  })

  it.each([null, undefined, 'page', {}])('rejects a non-envelope: %j', (value) => {
    expect(isUserPage(value)).toBe(false)
  })
})

describe('user write receipts', () => {
  it('validates the phone reveal receipt without accepting a masked value', () => {
    expect(isPhoneReveal({ id: '100', phone: '13800138000' })).toBe(true)
    expect(isPhoneReveal({ id: '100', phone: null })).toBe(true)
    expect(isPhoneReveal({ id: 100, phone: '13800138000' })).toBe(false)
    expect(isPhoneReveal({ id: '100', phone: '138****1234' })).toBe(false)
  })

  it('validates the idempotent status receipt', () => {
    expect(isUserStatusReceipt({ id: '100', status: 'DISABLED' })).toBe(true)
    expect(
      isUserStatusReceipt({ id: '100', status: 'NORMAL', updatedAt: '2026-12-09T02:00:00Z' }),
    ).toBe(true)
    expect(isUserStatusReceipt({ id: 100, status: 'DISABLED' })).toBe(false)
    expect(isUserStatusReceipt({ id: '100', status: 'ADMIN' })).toBe(false)
    expect(isUserStatusReceipt({ id: '100', status: 'NORMAL', phone: '13800138000' })).toBe(false)
  })
})
