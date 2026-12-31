import { afterEach, describe, expect, it, vi } from 'vitest'
import {
  getContest,
  getContestProblems,
  getContests,
  getContestStandings,
  getMyContests,
  registerContest,
  runContestSolution,
  submitContestSolution,
} from '@/api/contests'
import { isContestProblemView, isStandingsView } from '@/api/payload'
import { ApiError, clearCsrf } from '@/api/http'

const envelope = (data: unknown) => ({
  code: 0,
  data,
  message: 'OK',
  requestId: 'req-1',
  serverTime: '2026-12-01T10:00:00.000Z',
})

const summary = {
  contestId: '7',
  name: '公开赛',
  description: '简介',
  startAt: '2026-12-01T10:00:00Z',
  endAt: '2026-12-01T12:00:00Z',
  timeStatus: 'UPCOMING',
  publishStatus: 'PUBLISHED',
  settlementStatus: 'UNSETTLED',
  registrationCount: 3,
  registered: false,
  actionLabel: '未开赛',
  problemCount: null,
}

afterEach(() => {
  vi.unstubAllGlobals()
  clearCsrf()
})

describe('contest API contract', () => {
  it('reads public list, detail and standings through /api/v1', async () => {
    const fetchMock = vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input)
      if (url.includes('/api/v1/contests?') && url.includes('category=RECOMMENDED'))
        return new Response(
          JSON.stringify(envelope({ items: [summary], total: 1, pageNum: 1, pageSize: 20 })),
        )
      if (url.endsWith('/api/v1/contests/7')) return new Response(JSON.stringify(envelope(summary)))
      return new Response(
        JSON.stringify(
          envelope({
            contestId: '7',
            timeStatus: 'ENDED',
            settlementStatus: 'SETTLED',
            rankRevision: 1,
            settledAt: '2026-12-01T12:00:00Z',
            entries: [
              {
                rank: 1,
                userId: '42',
                nickname: '昵称',
                solved: 1,
                penalty: 2,
                lastAcMs: 60000,
                problems: [
                  {
                    position: 1,
                    status: 'SOLVED',
                    penaltyMinutes: 2,
                    firstAcceptedAt: '2026-12-01T10:01:00Z',
                  },
                ],
              },
            ],
          }),
        ),
      )
    })
    vi.stubGlobal('fetch', fetchMock)

    expect((await getContests({ category: 'RECOMMENDED', pageNum: 1, pageSize: 20 })).total).toBe(1)
    expect((await getContest('7')).actionLabel).toBe('未开赛')
    const board = await getContestStandings('7')
    expect(board.entries[0]?.rank).toBe(1)
    expect(fetchMock).toHaveBeenCalledTimes(3)
  })

  it('sends CSRF for registration, run and official submission with explicit scenario', async () => {
    const calls: { url: string; method: string; body: string; headers: Headers }[] = []
    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
        const url = String(input)
        const headers = new Headers(init?.headers)
        calls.push({ url, method: init?.method ?? 'GET', body: String(init?.body ?? ''), headers })
        const data = url.endsWith('/auth/csrf')
          ? { headerName: 'X-CSRF-Token', token: 'tok' }
          : url.endsWith('/register')
            ? { contestId: '7', registered: 'true' }
            : url.endsWith('/runs')
              ? { runId: '88' }
              : { submissionId: '99' }
        return new Response(JSON.stringify(envelope(data)))
      }),
    )

    await registerContest('7')
    await runContestSolution('7', {
      position: 1,
      sourceCode: 'a',
      customInput: '',
      requestKey: 'r-1',
    })
    await submitContestSolution('7', {
      position: 1,
      problemId: '1000',
      versionId: '500',
      language: 'JAVA_21',
      environmentId: 'java21',
      sourceCode: 'a',
      requestKey: 's-1',
      scenario: 'CONTEST',
    })

    const register = calls.find((c) => c.url.endsWith('/register'))
    expect(register?.headers.get('X-CSRF-Token')).toBe('tok')
    const submit = calls.find((c) => c.url.endsWith('/submissions'))
    expect(JSON.parse(submit?.body ?? '{}').scenario).toBe('CONTEST')
    expect(submit?.method).toBe('POST')
  })

  it('reads my contests and frozen problem views without hidden fields', async () => {
    const problem = {
      contestId: '7',
      position: 1,
      problemId: '1000',
      versionId: '500',
      problemNo: 1000,
      versionNo: 1,
      title: '题',
      difficulty: 'EASY',
      tags: [],
      statement: '题面',
      inputDescription: '输入',
      outputDescription: '输出',
      timeLimitCpuMs: 2000,
      timeLimitWallMs: 5000,
      memoryLimitMiB: 256,
      language: 'JAVA_21',
      samples: [],
    }
    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL) => {
        const url = String(input)
        const data = url.includes('/me/contests')
          ? {
              items: [
                { contest: summary, participation: '未参赛', rank: null, cancellationNotice: null },
              ],
              total: 1,
              pageNum: 1,
              pageSize: 20,
            }
          : [problem]
        return new Response(JSON.stringify(envelope(data)))
      }),
    )

    expect((await getMyContests({ pageNum: 1, pageSize: 20 })).items[0]?.participation).toBe(
      '未参赛',
    )
    expect((await getContestProblems('7'))[0]?.versionId).toBe('500')
    expect(isContestProblemView({ ...problem, materialJson: 'SECRET' })).toBe(false)
    expect(isStandingsView({ contestId: '7', entries: [{ sourceCode: 'x' }] })).toBe(false)
  })

  it('preserves backend rejection reason in ApiError data', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(
        async () =>
          new Response(
            JSON.stringify({
              code: 40300,
              data: { reason: 'REGISTRATION_CLOSED', detail: '报名已于开赛时间截止' },
              message: 'Access denied',
              requestId: 'req-1',
              serverTime: '2026-12-01T10:00:00.000Z',
            }),
            { status: 403 },
          ),
      ),
    )
    await registerContest('7').then(
      () => expect.fail('expected rejection'),
      (error: unknown) => {
        expect(error).toBeInstanceOf(ApiError)
        expect((error as ApiError).code).toBe(40300)
        expect((error as ApiError).data).toMatchObject({ reason: 'REGISTRATION_CLOSED' })
      },
    )
  })
})
