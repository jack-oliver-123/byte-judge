import { describe, expect, it } from 'vitest'
import { isPracticeStatus, isProblemPage, isSubmissionPage, queryString } from '@/api/payload'

const problem = {
  id: '9007199254740993',
  versionId: '9007199254740994',
  problemNo: 1000,
  versionNo: 1,
  title: 'A+B',
  difficulty: 'EASY',
  tags: null,
  practiceStatus: 'PASSED',
}

const submission = {
  id: '9007199254740995',
  problemId: '9007199254740993',
  readVersionId: '1',
  environmentId: 'java21',
  language: 'JAVA_21',
  sourceCode: 'class Main {}',
  scenario: 'POST_CONTEST',
  status: 'FINISHED',
  effectiveVerdict: 'AC',
  createdAt: '2026-01-01T00:00:00Z',
  contestId: null,
  verifiedVersionId: null,
}

describe('FR-03/09 payload guards — decimal strings and half-open filters', () => {
  it('requires personal status on the personal catalogue and rejects guest catalogue status', () => {
    expect(
      isProblemPage(
        {
          items: [problem],
          total: 1,
          pageNum: 1,
          pageSize: 10,
        },
        true,
      ),
    ).toBe(true)
    expect(
      isProblemPage(
        {
          items: [problem],
          total: 1,
          pageNum: 1,
          pageSize: 10,
        },
        false,
      ),
    ).toBe(false)
    expect(
      isProblemPage(
        {
          items: [{ ...problem, practiceStatus: undefined }],
          total: 1,
          pageNum: 1,
          pageSize: 10,
        },
        true,
      ),
    ).toBe(false)
  })

  it('accepts half-open history filters and sends empty values only when omitted', () => {
    expect(isSubmissionPage({ items: [submission], total: 1, pageNum: 1, pageSize: 10 })).toBe(true)
    expect(
      isSubmissionPage({
        items: [{ ...submission, contestId: '9007199254740997' }],
        total: 1,
        pageNum: 1,
        pageSize: 10,
      }),
    ).toBe(true)
    expect(isPracticeStatus('ATTEMPTED')).toBe(true)
    expect(isPracticeStatus('UNKNOWN')).toBe(false)
    expect(
      queryString({
        problemId: '9007199254740993',
        verdict: 'AC',
        status: 'FINISHED',
        scenario: 'POST_CONTEST',
        contestId: '9007199254740997',
        from: '2026-01-01T00:00:00Z',
        to: '2026-01-02T00:00:00Z',
        pageNum: 1,
        pageSize: 10,
      }),
    ).toContain('from=2026-01-01T00%3A00%3A00Z')
  })
})
