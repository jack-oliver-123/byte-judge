import { describe, expect, it } from 'vitest'
import { buildUserQuery, clampPage, hasUserConditions, normalizePhoneQuery } from './user-query'

describe('user query assembly', () => {
  it('trims conditions and keeps every non-empty field as an AND filter', () => {
    const query = buildUserQuery(
      {
        id: ' 42 ',
        phone: ' +86 138 0000 ',
        nickname: ' 小林 ',
        accountKeyword: ' LIN ',
        status: 'DISABLED',
      },
      { pageNum: 3, pageSize: 50 },
    )

    expect(query).toEqual({
      id: '42',
      phone: '+86 138 0000',
      nickname: '小林',
      accountKeyword: 'LIN',
      status: 'DISABLED',
      pageNum: 3,
      pageSize: 50,
    })
  })

  it('omits blank conditions and an unknown status', () => {
    const query = buildUserQuery(
      { id: '   ', phone: '', nickname: '  ', accountKeyword: '', status: 'ALL' },
      { pageNum: 1, pageSize: 10 },
    )

    expect(query).toEqual({ pageNum: 1, pageSize: 10 })
    expect(hasUserConditions({ id: ' ', status: 'ALL' })).toBe(false)
    expect(hasUserConditions({ phone: ' +8613800000000 ' })).toBe(true)
  })

  it('only trims the phone query, without normalizing digits or plus', () => {
    expect(normalizePhoneQuery('  138 0000 0000  ')).toBe('138 0000 0000')
    expect(normalizePhoneQuery(' +8613800000000 ')).toBe('+8613800000000')
  })
})

describe('page clamping', () => {
  it('defaults invalid page numbers and sizes', () => {
    expect(clampPage(0, 7)).toEqual({ pageNum: 1, pageSize: 20 })
    expect(clampPage(Number.NaN, 30)).toEqual({ pageNum: 1, pageSize: 20 })
    expect(clampPage(2, 10)).toEqual({ pageNum: 2, pageSize: 10 })
  })

  it('clamps an out-of-range page to the last page of the result', () => {
    expect(clampPage(9, 10, 15)).toEqual({ pageNum: 2, pageSize: 10 })
    expect(clampPage(3, 20, 0)).toEqual({ pageNum: 1, pageSize: 20 })
    expect(clampPage(2, 10, 10)).toEqual({ pageNum: 1, pageSize: 10 })
  })
})
