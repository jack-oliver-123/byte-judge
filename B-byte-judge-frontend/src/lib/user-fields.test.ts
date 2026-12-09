import { describe, expect, it } from 'vitest'
import {
  displayMaskedPhone,
  isFullPhone,
  isMaskedPhone,
  isUserStatus,
  maxRevealReasonLength,
  revealReasonIssue,
  userStatusLabel,
} from './user-fields'

describe('masked phone display', () => {
  it.each(['138****1234', '*******', '+86******34', '138*1234'])(
    'accepts a masked value: %s',
    (value) => {
      expect(isMaskedPhone(value)).toBe(true)
      expect(displayMaskedPhone(value)).toBe(value)
    },
  )

  it('accepts a missing phone', () => {
    expect(isMaskedPhone(null)).toBe(true)
    expect(displayMaskedPhone(null)).toBe('—')
    expect(displayMaskedPhone(undefined)).toBe('—')
  })

  it.each(['13800138000', '13812345678', 'abc***1234', '*', '+****1234', '138**12**34'])(
    'rejects a value that is not a compliant mask: %s',
    (value) => {
      expect(isMaskedPhone(value)).toBe(false)
      expect(displayMaskedPhone(value)).toBe('—')
    },
  )

  it('only accepts normalized full numbers on the reveal receipt', () => {
    expect(isFullPhone('13800138000')).toBe(true)
    expect(isFullPhone('+13812345678')).toBe(true)
    expect(isFullPhone('138****1234')).toBe(false)
    expect(isFullPhone('138 0000 0000')).toBe(false)
  })
})

describe('user status text', () => {
  it('maps known statuses only', () => {
    expect(isUserStatus('NORMAL')).toBe(true)
    expect(isUserStatus('DISABLED')).toBe(true)
    expect(isUserStatus('ADMIN')).toBe(false)
    expect(userStatusLabel('NORMAL')).toBe('正常')
    expect(userStatusLabel('DISABLED')).toBe('已禁用')
  })
})

describe('phone reveal reason', () => {
  it('validates the trimmed reason by Unicode code points', () => {
    expect(revealReasonIssue('   ')).toBe('empty')
    expect(revealReasonIssue(' 核对报名信息 ')).toBe(null)
    expect(revealReasonIssue('中'.repeat(maxRevealReasonLength))).toBe(null)
    expect(revealReasonIssue('中'.repeat(maxRevealReasonLength + 1))).toBe('too-long')
    expect(revealReasonIssue('😀'.repeat(maxRevealReasonLength + 1))).toBe('too-long')
    expect(revealReasonIssue(`  ${'😀'.repeat(maxRevealReasonLength)}  `)).toBe(null)
  })
})
