import { describe, expect, it } from 'vitest'
import {
  isHistoricalProblem,
  isProblemDetail,
  isProblemNavigation,
  isProblemPage,
  isRunResult,
  isStatistics,
  isSubmissionDetail,
  isSubmissionPage,
  isUserProfile,
  queryString,
} from '@/api/payload'

const summary = {
  id: '1',
  versionId: '500',
  problemNo: 1,
  versionNo: 7,
  title: 'A+B',
  difficulty: 'EASY',
  tags: null,
}

const record = {
  id: '1',
  problemId: '2',
  readVersionId: '7',
  environmentId: 'java21',
  language: 'JAVA_21',
  sourceCode: 'class Main {}',
  scenario: 'PRACTICE',
  status: 'WAITING',
  effectiveVerdict: null,
  contestId: null,
  verifiedVersionId: null,
  createdAt: '2026-01-01T00:00:00Z',
}

describe('payload guards — backend source of truth', () => {
  it('accepts GET /users/me/profile {nickname,bio,phone} and rejects missing or identity fields', () => {
    expect(isUserProfile({ nickname: null, bio: null, phone: null })).toBe(true)
    expect(isUserProfile({ nickname: '我', bio: '简介', phone: '+8613800138000' })).toBe(true)
    expect(isUserProfile({ nickname: null, bio: null })).toBe(false) // missing phone
    expect(isUserProfile({ nickname: null })).toBe(false) // missing bio
    expect(isUserProfile({ bio: null })).toBe(false) // missing nickname
    expect(isUserProfile({ account: 'user', role: 'user' })).toBe(false)
  })

  it('accepts public and personal catalogue projections and rejects mixed privacy', () => {
    expect(isProblemPage({ items: [summary], total: 1, pageNum: 1, pageSize: 10 })).toBe(true)
    expect(
      isProblemPage(
        { items: [{ ...summary, practiceStatus: 'PASSED' }], total: 1, pageNum: 1, pageSize: 10 },
        true,
      ),
    ).toBe(true)
    expect(
      isProblemPage(
        { items: [{ ...summary, practiceStatus: 'PASSED' }], total: 1, pageNum: 1, pageSize: 10 },
        false,
      ),
    ).toBe(false)
    expect(
      isProblemDetail({
        ...summary,
        statement: '求 A+B',
        inputDescription: '两个整数',
        outputDescription: '输出和',
        timeLimitCpuMs: 1000,
        timeLimitWallMs: 2000,
        memoryLimitMiB: 256,
        language: 'JAVA_21',
        samples: [
          { kind: 'SAMPLE_INPUT', caseOrder: 1, content: '1 2' },
          { kind: 'SAMPLE_OUTPUT', caseOrder: 1, content: '3' },
        ],
      }),
    ).toBe(true)
    expect(isProblemDetail({ ...summary, programBase64: 'x', statement: 'x' })).toBe(false)
    expect(isProblemDetail({ ...summary, samples: [{ input: '1', output: '2' }] })).toBe(false)
    expect(
      isHistoricalProblem({
        ...summary,
        statement: '历史题面',
        inputDescription: '输入',
        outputDescription: '输出',
        timeLimitCpuMs: 1000,
        timeLimitWallMs: 2000,
        memoryLimitMiB: 256,
        language: 'JAVA_21',
        samples: [],
      }),
    ).toBe(true)
  })

  it('accepts navigation {previous,next} and rejects {prev,next}', () => {
    expect(isProblemNavigation({ previous: summary, next: null })).toBe(true)
    expect(isProblemNavigation({ prev: summary, next: null })).toBe(false)
  })

  it('accepts SubmissionRecord and rejects old briefing fields', () => {
    expect(isSubmissionPage({ items: [record], total: 1, pageNum: 1, pageSize: 10 })).toBe(true)
    expect(
      isSubmissionDetail({
        ...record,
        rounds: [
          {
            id: '1',
            submissionId: '1',
            roundNo: 1,
            status: 'WAITING',
            verdict: null,
            diagnostics: null,
          },
        ],
      }),
    ).toBe(true)
    const { sourceCode: _removed, ...withoutSource } = record
    expect(isSubmissionDetail({ ...withoutSource, source: 'x', rounds: [] })).toBe(false)
    expect(isSubmissionDetail({ ...record, status: 'QUEUED', rounds: [] })).toBe(false)
  })

  it('accepts RunRecord with WAITING and no verdict', () => {
    expect(
      isRunResult({
        id: '1',
        problemId: '2',
        sourceCode: 'class Main {}',
        customInput: '1 2',
        status: 'WAITING',
        verdict: null,
        stdout: null,
        stderr: null,
        stdoutTruncated: false,
        stderrTruncated: false,
        createdAt: '2026-01-01T00:00:00Z',
      }),
    ).toBe(true)
  })

  it('accepts a completed RUN verdict but rejects submission verdicts on RUN', () => {
    const base = {
      id: '3',
      problemId: '2',
      sourceCode: 'class Main {}',
      customInput: '1 2',
      stdout: 'ok',
      stderr: null,
      stdoutTruncated: false,
      stderrTruncated: false,
      createdAt: '2026-01-01T00:00:00Z',
    }
    expect(isRunResult({ ...base, status: 'FINISHED', verdict: 'RUN_COMPLETED' })).toBe(true)
    expect(isRunResult({ ...base, status: 'FINISHED', verdict: 'COMPILE_ERROR' })).toBe(true)
    expect(isRunResult({ ...base, status: 'FINISHED', verdict: 'AC' })).toBe(false)
    expect(isRunResult({ ...base, status: 'FINISHED', verdict: 'WA' })).toBe(false)
  })

  it('rejects FAILED submission status not allowed by the DB constraint', () => {
    expect(
      isSubmissionPage({
        items: [{ ...record, status: 'FAILED' }],
        total: 1,
        pageNum: 1,
        pageSize: 10,
      }),
    ).toBe(false)
  })

  it('accepts Statistics {submissions,accepted,passedProblems,passedProblemIds}', () => {
    expect(
      isStatistics({ submissions: 3, accepted: 1, passedProblems: 1, passedProblemIds: ['2'] }),
    ).toBe(true)
    expect(isStatistics({ submissionCount: 3, acceptedCount: 1, solvedProblemCount: 1 })).toBe(
      false,
    )
  })

  it('rejects unsafe numeric Java long ids in JSON responses', () => {
    expect(
      isSubmissionPage({
        items: [{ ...record, id: 9007199254740991 }],
        total: 1,
        pageNum: 1,
        pageSize: 10,
      }),
    ).toBe(false)
    expect(
      isStatistics({ submissions: 1, accepted: 0, passedProblems: 0, passedProblemIds: [2] }),
    ).toBe(false)
    expect(
      isRunResult({
        id: 3,
        problemId: '2',
        sourceCode: 'x',
        customInput: '',
        status: 'WAITING',
        verdict: null,
        stdout: null,
        stderr: null,
        stdoutTruncated: false,
        stderrTruncated: false,
        createdAt: 't',
      }),
    ).toBe(false)
  })

  it('serializes only defined query parameters (tags plural)', () => {
    expect(
      queryString({ keyword: 'a b', difficulty: '', tags: 'DP', pageNum: 2, pageSize: 20 }),
    ).toBe('?keyword=a+b&tags=DP&pageNum=2&pageSize=20')
  })
})
