import { describe, expect, it } from 'vitest'
import {
  isProblemDetail,
  isProblemPage,
  isRunResult,
  isSubmissionDetail,
  isUserProfile,
  queryString,
} from '@/api/payload'

const identity = { userId: '1', account: 'user', role: 'user' }

describe('payload guards', () => {
  it('accepts a valid profile and rejects one missing identity fields', () => {
    expect(isUserProfile({ ...identity, nickname: null, bio: null, phone: null })).toBe(true)
    expect(isUserProfile({ account: 'user', role: 'user' })).toBe(false)
  })

  it('accepts a problem page and detail with frozen field names', () => {
    const summary = {
      id: '1',
      problemNo: 1,
      title: 'A+B',
      difficulty: 'EASY',
      tags: null,
    }
    expect(
      isProblemPage({ items: [summary], total: 1, pageNum: 1, pageSize: 10 }),
    ).toBe(true)
    expect(
      isProblemDetail({
        ...summary,
        versionId: '99',
        statement: '求 A+B',
        inputDescription: '两个整数',
        outputDescription: '输出和',
        samples: [{ caseOrder: 1, input: '1 2', output: '3' }],
        timeLimitCpuMs: 1000,
        timeLimitWallMs: 2000,
        memoryLimitMiB: 256,
        environmentId: 'java21',
        language: 'JAVA_21',
        compareRule: null,
        entryPoint: 'Main.main',
      }),
    ).toBe(true)
    expect(isProblemDetail({ ...summary, statement: 123 })).toBe(false)
  })

  it('rejects non-decimal ids and unknown enums', () => {
    expect(isProblemDetail({ id: 'x' })).toBe(false)
    expect(isRunResult({ id: '1', status: 'FINISHED', verdict: 'XYZ' })).toBe(false)
  })

  it('accepts a submission detail with rounds', () => {
    expect(
      isSubmissionDetail({
        id: '1',
        problemId: '2',
        problemNo: 1,
        problemTitle: 'A+B',
        language: 'JAVA_21',
        context: 'PRACTICE',
        acceptedAt: null,
        status: 'FINISHED',
        effectiveVerdict: 'AC',
        latestRoundStatus: 'FINISHED',
        source: 'class Main {}',
        versionId: '99',
        environmentId: 'java21',
        rounds: [],
      }),
    ).toBe(true)
  })

  it('serializes only defined query parameters', () => {
    expect(
      queryString({ keyword: 'a b', difficulty: '', pageNum: 2, pageSize: 20 }),
    ).toBe('?keyword=a+b&pageNum=2&pageSize=20')
  })
})
