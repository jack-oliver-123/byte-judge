import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { effectScope, nextTick, ref } from 'vue'
import { clearCsrf } from '@/api/http'
import type { ProblemDetail, PublicationView } from '@/types/api'
import { useDraftPublication } from './use-draft-publication'

const digest = 'a'.repeat(64)

const draft: ProblemDetail = {
  id: '100',
  draftId: '200',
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
  tags: [],
  timeLimitCpuMs: null,
  timeLimitWallMs: null,
  memoryLimitMiB: null,
  artifacts: [],
  programs: [],
}

const fetcher = vi.fn<typeof fetch>()
let scope: ReturnType<typeof effectScope>

function envelope(data: unknown, status = 200, code = 0) {
  return Response.json({ code, data, message: 'message', requestId: 'request-1' }, { status })
}

function csrf() {
  return envelope({ headerName: 'X-CSRF-TOKEN', token: 'token' })
}

function history() {
  return fetcher.mock.calls.map(([path, options]) => `${options?.method} ${path}`)
}

function posts() {
  return history().filter((request) => request.startsWith('POST '))
}

function publicationReads() {
  return history().filter((request) => request === 'GET /api/v1/admin/problems/100/publication')
}

/** 让挂在 watch 上的异步读取跑完（mock 的 fetch 立即 resolve，几个微任务就够）。 */
async function settle() {
  await nextTick()
  for (let tick = 0; tick < 8; tick++) await Promise.resolve()
}

function view(overrides: Partial<PublicationView> = {}): PublicationView {
  return {
    id: '100',
    problemNo: 1,
    problemStatus: 'PUBLISHED',
    repeated: false,
    version: {
      versionId: '456',
      versionNo: 1,
      draftRevision: 4,
      contentDigest: digest,
      language: 'JAVA_21',
      environmentId: 'java-21-local',
      validationRoundId: '789',
      status: 'PUBLISHED',
      publishedAt: '2026-12-09T10:00:00Z',
      withdrawnAt: null,
    },
    ...overrides,
  }
}

const unpublished = view({ problemStatus: 'DRAFT', version: null, repeated: false })

function setup(overrides: { detail?: ProblemDetail; dirty?: boolean; disabled?: boolean } = {}) {
  const detail = ref<ProblemDetail | null>(overrides.detail ?? draft)
  const dirty = ref(overrides.dirty ?? false)
  const disabled = ref(overrides.disabled ?? false)
  const csrfExpired = ref(false)
  const adopted: string[] = []
  const logins: (string | null)[] = []
  let generation = 0
  const publication = scope.run(() =>
    useDraftPublication({
      detail,
      dirty,
      disabled,
      csrfExpired,
      environmentId: 'java-21-local',
      beginRequest: () => {
        const current = ++generation
        return () => current === generation
      },
      adoptStatus: (status) => {
        adopted.push(status)
        if (detail.value) detail.value = { ...detail.value, status }
      },
      onLoginRequired: (requestId) => logins.push(requestId),
    }),
  )!
  return { detail, dirty, disabled, csrfExpired, adopted, logins, publication }
}

beforeEach(() => {
  clearCsrf()
  fetcher.mockReset()
  fetcher.mockResolvedValue(envelope(unpublished))
  vi.stubGlobal('fetch', fetcher)
  scope = effectScope()
})

afterEach(() => {
  scope.stop()
  vi.unstubAllGlobals()
})

describe('publication actions', () => {
  it('publishes the current revision and adopts the served status', async () => {
    const { publication, adopted } = setup()
    fetcher.mockResolvedValueOnce(csrf()).mockResolvedValueOnce(envelope(view()))

    await publication.publish()

    expect(fetcher).toHaveBeenCalledWith(
      '/api/v1/admin/problems/100/publication',
      expect.objectContaining({
        method: 'POST',
        body: JSON.stringify({
          expectedRevision: 4,
          language: 'JAVA_21',
          environmentId: 'java-21-local',
        }),
        headers: expect.objectContaining({ 'X-CSRF-TOKEN': 'token' }),
      }),
    )
    expect(publication.message.value).toContain('已发布为版本 V1')
    expect(publication.state.value?.version?.versionNo).toBe(1)
    expect(adopted).toEqual(['PUBLISHED'])
    expect(publication.busy.value).toBeNull()
  })

  it('treats repeated=true as success and says no new version was created', async () => {
    const { publication } = setup()
    fetcher.mockResolvedValueOnce(csrf()).mockResolvedValueOnce(envelope(view({ repeated: true })))

    await publication.publish()

    expect(publication.message.value).toContain('已是当前发布版本')
    expect(publication.message.value).toContain('没有产生新版本')
    expect(publication.failure.value).toBeNull()
    expect(posts()).toHaveLength(1)
  })

  it('does not publish unsaved input', async () => {
    const { publication } = setup({ dirty: true })

    await publication.publish()

    expect(history()).toEqual([])
    expect(publication.busy.value).toBeNull()
  })

  it('withdraws a served problem and adopts the draft status', async () => {
    const { publication, adopted } = setup({ detail: { ...draft, status: 'PUBLISHED' } })
    fetcher
      .mockResolvedValueOnce(csrf())
      .mockResolvedValueOnce(envelope(view({ problemStatus: 'DRAFT' })))

    await publication.withdraw()

    expect(fetcher).toHaveBeenCalledWith(
      '/api/v1/admin/problems/100/publication/withdrawal',
      expect.objectContaining({
        method: 'POST',
        body: JSON.stringify({ expectedRevision: 4 }),
      }),
    )
    expect(publication.message.value).toContain('已下架')
    expect(adopted.at(-1)).toBe('DRAFT')
  })
})

describe('publication failures', () => {
  it.each([
    ['REVISION_CHANGED', 'reload-draft'],
    ['CONTENT_CHANGED', 'reload-draft'],
    ['ENVIRONMENT_MISMATCH', 'goto-validation'],
    ['VALIDATION_NOT_PASSED', 'goto-validation'],
    ['ALREADY_PUBLISHED', 'withdraw-first'],
  ] as const)(
    'turns a %s gate rejection into the %s next step without replaying the POST',
    async (reason, action) => {
      const { publication } = setup()
      fetcher.mockResolvedValueOnce(csrf()).mockResolvedValueOnce(
        envelope(
          { reason, currentRevision: 5, currentContentDigest: digest },
          409,
          40910,
        ),
      )

      await publication.publish()

      expect(publication.failure.value?.reason).toBe(reason)
      expect(publication.failure.value?.action).toBe(action)
      expect(posts()).toHaveLength(1)
      // 闸门拒绝说明本页与服务器不一致：重新读一次发布状态，但不重放写请求。
      expect(publicationReads()).toHaveLength(1)
      expect(publication.busy.value).toBeNull()
    },
  )

  it('does not replay a revision-changed rejection on its own', async () => {
    const { publication } = setup()
    fetcher
      .mockResolvedValueOnce(csrf())
      .mockResolvedValueOnce(
        envelope(
          { reason: 'REVISION_CHANGED', currentRevision: 5, currentContentDigest: digest },
          409,
          40910,
        ),
      )

    await publication.publish()
    await settle()

    expect(posts()).toHaveLength(1)
    expect(publication.failure.value?.detail).toContain('r4')
    expect(publication.failure.value?.detail).toContain('r5')
    expect(publication.failure.value?.detail).toContain('当前输入已保留')
  })

  it('asks for a manual retry after refreshing an expired CSRF token', async () => {
    const { publication, csrfExpired } = setup()
    fetcher
      .mockResolvedValueOnce(csrf())
      .mockResolvedValueOnce(envelope(null, 403, 40301))
      .mockResolvedValueOnce(envelope({ headerName: 'X-CSRF-TOKEN', token: 'fresh' }))

    await publication.publish()

    expect(publication.message.value).toContain('安全凭据已更新')
    expect(publication.message.value).toContain('请手动再次发布')
    expect(csrfExpired.value).toBe(false)
    expect(posts()).toHaveLength(1)
  })

  it('stops on a rejected publish and does not read the state back', async () => {
    const { publication } = setup()
    fetcher
      .mockResolvedValueOnce(csrf())
      .mockResolvedValueOnce(envelope(null, 404, 40400))

    await publication.publish()

    expect(publication.blocked.value).toBe(true)
    expect(publication.message.value).toContain('已停止发布')
    expect(publicationReads()).toHaveLength(0)
    await publication.publish()
    expect(posts()).toHaveLength(1)
  })

  it('says the request never left when the CSRF token is unavailable', async () => {
    const { publication } = setup()
    fetcher.mockRejectedValueOnce(new Error('token endpoint down'))

    await publication.publish()

    expect(publication.message.value).toContain('发布请求未送达')
    expect(posts()).toHaveLength(0)
    expect(publication.needsConfirm.value).toBe(false)
  })

  it('reports an expired login without replaying or reading back', async () => {
    const { publication, logins } = setup()
    fetcher.mockResolvedValueOnce(csrf()).mockResolvedValueOnce(envelope(null, 401, 40100))

    await publication.publish()

    expect(logins).toEqual(['request-1'])
    expect(publication.message.value).toContain('登录已失效')
    expect(posts()).toHaveLength(1)
    expect(publicationReads()).toHaveLength(0)
  })
})

describe('unknown outcomes', () => {
  it('only re-reads the state after a lost response instead of replaying the publish', async () => {
    const { publication } = setup()
    fetcher
      .mockResolvedValueOnce(csrf())
      .mockRejectedValueOnce(new Error('connection lost'))
      .mockResolvedValueOnce(envelope(unpublished))

    await publication.publish()

    expect(publication.message.value).toContain('发布结果待确认')
    expect(publication.message.value).toContain('请核对后手动重试')
    expect(posts()).toHaveLength(1)
    expect(publicationReads()).toHaveLength(1)
    expect(publication.needsConfirm.value).toBe(false)
  })

  it('confirms the publish by hand when the readback after a lost response also fails', async () => {
    const { publication } = setup()
    fetcher
      .mockResolvedValueOnce(csrf())
      .mockRejectedValueOnce(new Error('connection lost'))
      .mockRejectedValueOnce(new Error('readback unavailable'))

    await publication.publish()

    expect(publication.needsConfirm.value).toBe(true)
    expect(publication.message.value).toContain('发布结果仍待确认')
    expect(publication.message.value).toContain('不会自动重试')

    fetcher.mockResolvedValueOnce(envelope(view()))
    await publication.recheck()

    expect(publication.needsConfirm.value).toBe(false)
    expect(publication.message.value).toContain('发布结果已确认')
    expect(publication.message.value).toContain('V1')
    expect(posts()).toHaveLength(1)
  })

  it('keeps the outcome unknown when the readback still shows another version', async () => {
    const { publication } = setup()
    fetcher
      .mockResolvedValueOnce(csrf())
      .mockRejectedValueOnce(new Error('connection lost'))
      .mockResolvedValueOnce(
        envelope(view({ version: { ...view().version!, draftRevision: 3 } })),
      )

    await publication.publish()

    expect(publication.message.value).toContain('服务器当前仍在服务其他版本')
    expect(publication.message.value).toContain('请核对后手动重试')
    expect(posts()).toHaveLength(1)
  })
})

describe('initial state read', () => {
  it('does not read a version for a draft that was never published', async () => {
    setup()

    expect(publicationReads()).toHaveLength(0)
  })

  it('reads the served version for a problem that was ever published', async () => {
    fetcher.mockResolvedValueOnce(envelope(view()))
    const { publication } = setup({
      detail: { ...draft, status: 'PUBLISHED', everPublished: true },
    })

    expect(publicationReads()).toHaveLength(1)
    await settle()
    expect(publication.state.value?.version?.versionNo).toBe(1)
    expect(publication.loading.value).toBe(false)
  })

  it('reads the version again when the route moves to another problem', async () => {
    const { detail, publication } = setup()
    fetcher.mockResolvedValueOnce(
      envelope(view({ version: { ...view().version!, draftRevision: 3 } })),
    )

    detail.value = { ...draft, id: '101', status: 'PUBLISHED', everPublished: true }
    await settle()

    expect(history()).toContain('GET /api/v1/admin/problems/101/publication')
    expect(publication.state.value?.problemStatus).toBe('PUBLISHED')
    // 在服版本的修订号与草稿不同，页面据此提示「草稿已有新内容」。
    expect(publication.served.value?.draftRevision).toBe(3)
  })
})
