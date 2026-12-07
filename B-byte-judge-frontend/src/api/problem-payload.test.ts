import { describe, expect, it } from 'vitest'
import { isProblemDetail } from './problem-payload'
import type { ProblemDetail } from '@/types/api'

function detail(overrides: Partial<ProblemDetail> = {}): ProblemDetail {
  return {
    id: 'problem-1',
    draftId: 'draft-1',
    problemNo: 1,
    title: '两数之和',
    difficulty: null,
    status: 'DRAFT',
    revision: 4,
    createdAt: null,
    updatedAt: null,
    everPublished: false,
    statement: null,
    inputDescription: null,
    outputDescription: null,
    tags: null,
    timeLimitCpuMs: null,
    timeLimitWallMs: null,
    memoryLimitMiB: null,
    artifacts: [],
    ...overrides,
  }
}

describe('problem detail payload', () => {
  it('accepts a complete draft detail', () => {
    expect(isProblemDetail(detail())).toBe(true)
  })

  it.each([null, undefined, 'ok', {}])('rejects an invalid response: %j', (value) => {
    expect(isProblemDetail(value)).toBe(false)
  })

  it.each([
    { revision: 1.5 },
    { revision: -1 },
    { id: 7 },
    { artifacts: 'none' },
    { tags: [1] },
    { memoryLimitMiB: '64' },
  ])('rejects a malformed draft detail: %j', (overrides) => {
    expect(isProblemDetail({ ...detail(), ...overrides })).toBe(false)
  })
})
