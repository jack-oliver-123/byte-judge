import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { effectScope, reactive } from 'vue'
import { clearCsrf } from '@/api/http'
import { writeDraftCache } from '@/lib/draft-cache'
import { fieldsFromForm, formFromFields } from '@/lib/problem-fields'
import type { ArtifactManifest, AuthIdentity, ProblemDetail } from '@/types/api'
import { useDraftSession } from './use-draft-session'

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
const receipt: ArtifactManifest = {
  artifactId: '300',
  kind: 'SAMPLE_INPUT',
  caseOrder: 1,
  displayOrder: 0,
  fileName: 'sample.in',
  byteSize: 0,
  contentDigest: 'a'.repeat(64),
}
const identity: AuthIdentity = { userId: '123', account: 'admin', role: 'admin' }
const fetcher = vi.fn<typeof fetch>()
let scope: ReturnType<typeof effectScope>
let storage: Map<string, string>

function envelope(data: unknown, status = 200, code = 0) {
  return Response.json({ code, data, message: 'message', requestId: 'request-1' }, { status })
}

function csrf() {
  return envelope({ headerName: 'X-CSRF-TOKEN', token: 'token' })
}

function history() {
  return fetcher.mock.calls.map(([path, options]) => `${options?.method} ${path}`)
}

function createSession() {
  return scope.run(() =>
    useDraftSession(reactive({ identity, leaving: false, restore: async () => true })),
  )!
}

async function openDraft() {
  const session = createSession()
  fetcher.mockResolvedValueOnce(envelope(draft))
  await session.load(draft.id)
  return session
}

beforeEach(() => {
  clearCsrf()
  vi.useFakeTimers()
  fetcher.mockReset()
  storage = new Map()
  vi.stubGlobal('fetch', fetcher)
  vi.stubGlobal('window', {
    setTimeout,
    clearTimeout,
    sessionStorage: {
      getItem: (key: string) => storage.get(key) ?? null,
      setItem: (key: string, value: string) => storage.set(key, value),
      removeItem: (key: string) => storage.delete(key),
    },
  })
  scope = effectScope()
})

afterEach(() => {
  scope.stop()
  vi.useRealTimers()
  vi.unstubAllGlobals()
})

describe('draft session', () => {
  it('keeps the route unloaded when the detail belongs to another problem', async () => {
    const session = createSession()
    fetcher.mockResolvedValueOnce(envelope({ ...draft, id: '101' }))
    await session.load(draft.id)

    expect(session.editor.detail.value).toBeNull()
    expect(session.editor.message.value).toContain('草稿读取失败')
  })

  it('preserves the cached form and the local base revision until a conflict is confirmed', async () => {
    const form = { ...formFromFields(draft), title: '本地暂存' }
    writeDraftCache({
      userId: identity.userId,
      problemId: draft.id,
      problemNo: draft.problemNo,
      draftId: draft.draftId,
      revision: draft.revision,
      form,
      updatedAt: '',
    })
    const session = createSession()
    const server = { ...draft, revision: 5, title: '服务器修改' }
    fetcher.mockResolvedValueOnce(envelope(server))
    await session.load(draft.id)

    expect(session.review.conflict.value?.local).toMatchObject({ title: '本地暂存' })
    expect(session.review.conflict.value?.localRevision).toBe(4)
    session.review.confirmMerge(fieldsFromForm(form).fields!, server)
    expect(session.editor.dirty.value).toBe(true)
    expect(session.editor.form.title).toBe('本地暂存')
    expect(history()).toEqual(['GET /api/v1/admin/problems/100'])
  })

  it('routes a revision-changed cache mount through the shared reconcile judge', async () => {
    const form = { ...formFromFields(draft), title: '本地暂存' }
    writeDraftCache({
      userId: identity.userId,
      problemId: draft.id,
      problemNo: draft.problemNo,
      draftId: draft.draftId,
      revision: 3,
      form,
      updatedAt: '',
    })
    const session = createSession()
    const server = { ...draft, revision: 5, title: '服务器修改' }
    fetcher.mockResolvedValueOnce(envelope(server))
    await session.load(draft.id)

    expect(session.review.conflict.value?.local).toMatchObject({ title: '本地暂存' })
    expect(session.review.conflict.value?.localRevision).toBe(3)
    expect(session.review.conflict.value?.server).toEqual(server)
    expect(session.cache.restore.value).toBeNull()
  })

  it('keeps an invalid cache mount in restore instead of opening a conflict', async () => {
    const form = { ...formFromFields(draft), title: '本地暂存' }
    writeDraftCache({
      userId: identity.userId,
      problemId: draft.id,
      problemNo: draft.problemNo,
      draftId: draft.draftId,
      revision: 3,
      form,
      updatedAt: '',
    })
    const stored = JSON.parse(storage.get(`byte-judge.draft.${identity.userId}.${draft.id}`)!) as {
      form: { title: string }
    }
    stored.form.title = ''
    storage.set(`byte-judge.draft.${identity.userId}.${draft.id}`, JSON.stringify(stored))
    const session = createSession()
    fetcher.mockResolvedValueOnce(envelope({ ...draft, revision: 5, title: '服务器修改' }))
    await session.load(draft.id)

    expect(session.review.conflict.value).toBeNull()
    expect(session.cache.restore.value?.form.title).toBe('')
    expect(session.cache.restore.value?.draft.revision).toBe(3)
  })

  it('opens an explicit 409 only with valid detail from the same draft', async () => {
    const session = await openDraft()
    session.editor.form.title = '本地修改'
    fetcher
      .mockResolvedValueOnce(csrf())
      .mockResolvedValueOnce(envelope({ ...draft, revision: 5, title: '服务器修改' }, 409, 40910))
    await session.editor.save()

    expect(session.review.conflict.value?.local).toMatchObject({ title: '本地修改' })
    expect(session.review.conflict.value?.server.revision).toBe(5)
    expect(session.editor.detail.value?.revision).toBe(4)
    expect(history().at(-1)).toBe('PATCH /api/v1/admin/problems/100/draft')
  })

  it.each([{ draftId: '201' }, { artifacts: [null] }])(
    'keeps 409 a known rejection when its conflict detail is unusable: %j',
    async (overrides) => {
      const session = await openDraft()
      session.editor.form.title = '本地修改'
      fetcher
        .mockResolvedValueOnce(csrf())
        .mockResolvedValueOnce(envelope({ ...draft, revision: 5, ...overrides }, 409, 40910))
      await session.editor.save()

      expect(session.review.conflict.value).toBeNull()
      expect(session.recovery.pending.value).toBe(false)
      expect(session.editor.stopped.value).toBe(true)
      expect(session.editor.form.title).toBe('本地修改')
      expect(history()).toHaveLength(3)
    },
  )

  it('keeps an unknown save pending on an older readback and only retries the read', async () => {
    const session = await openDraft()
    session.editor.form.title = '本地修改'
    fetcher.mockResolvedValueOnce(csrf()).mockRejectedValueOnce(new Error('connection lost'))
    fetcher.mockResolvedValueOnce(envelope({ ...draft, title: '本地修改', revision: 3 }))
    await session.editor.save()

    expect(session.recovery.pending.value).toBe(true)
    expect(session.editor.frozen.value).toBe(true)
    expect(session.editor.detail.value?.revision).toBe(4)
    expect(storage.size).toBe(1)

    fetcher.mockResolvedValueOnce(envelope({ ...draft, title: '本地修改', revision: 5 }))
    await session.recovery.recheckPending()
    expect(session.recovery.pending.value).toBe(false)
    expect(session.editor.dirty.value).toBe(false)
    expect(session.editor.message.value).toContain('已与服务器同步')
    expect(storage.size).toBe(0)
    expect(history()).toEqual([
      'GET /api/v1/admin/problems/100',
      'GET /api/v1/auth/csrf',
      'PATCH /api/v1/admin/problems/100/draft',
      'GET /api/v1/admin/problems/100',
      'GET /api/v1/admin/problems/100',
    ])
  })

  it.each([{ contentDigest: '?' }, { caseOrder: 2 }])(
    'checks the requested slot after an unusable upload receipt: %j',
    async (overrides) => {
      const session = await openDraft()
      fetcher
        .mockResolvedValueOnce(csrf())
        .mockResolvedValueOnce(envelope({ ...receipt, ...overrides }))
      fetcher.mockRejectedValueOnce(new Error('readback unavailable'))
      await session.artifacts.register({
        ...receipt,
        kind: 'SAMPLE_INPUT',
        file: new File([], 'sample.in'),
      })

      expect(session.artifacts.needsRefresh.value).toBe(true)
      expect(session.navigation.logoutState.value).toBe('unsaved')
      expect(session.navigation.shouldWarnBeforeUnload.value).toBe(true)
      expect(session.editor.frozen.value).toBe(true)
      expect(session.artifacts.message.value).toContain('上传结果待确认')
      fetcher.mockResolvedValueOnce(envelope({ ...draft, revision: 5, artifacts: [receipt] }))
      await session.artifacts.recheck()

      expect(session.artifacts.needsRefresh.value).toBe(false)
      expect(session.artifacts.registeredId.value).toBe('')
      expect(session.artifacts.message.value).toContain('该槽位已有文件')
      expect(history().filter((request) => request.startsWith('POST '))).toHaveLength(1)
    },
  )

  it('saves a local edit against the revision confirmed by an artifact-only refresh', async () => {
    const session = await openDraft()
    session.editor.form.title = '本地修改'
    const refreshed = { ...draft, revision: 5, artifacts: [receipt] }
    fetcher
      .mockResolvedValueOnce(csrf())
      .mockResolvedValueOnce(envelope({ ...receipt, fileName: undefined }))
    fetcher.mockResolvedValueOnce(envelope(refreshed))
    await session.artifacts.register({
      ...receipt,
      kind: 'SAMPLE_INPUT',
      file: new File([], 'sample.in'),
    })

    expect(session.review.conflict.value).toBeNull()
    expect(session.editor.dirty.value).toBe(true)
    expect(session.artifacts.registeredId.value).toBe('300')
    fetcher.mockResolvedValueOnce(envelope({ ...refreshed, title: '本地修改', revision: 6 }))
    await session.editor.save()

    expect(fetcher).toHaveBeenLastCalledWith(
      '/api/v1/admin/problems/100/draft',
      expect.objectContaining({
        method: 'PATCH',
        body: expect.stringContaining('"expectedRevision":5'),
      }),
    )
    expect(session.editor.detail.value?.title).toBe('本地修改')
    expect(session.editor.dirty.value).toBe(false)
  })

  it('keeps invalid raw input across upload drift and requires revision review before saving', async () => {
    const session = await openDraft()
    session.editor.form.title = ''
    fetcher.mockResolvedValueOnce(csrf()).mockResolvedValueOnce(envelope(receipt))
    fetcher.mockResolvedValueOnce(
      envelope({ ...draft, title: '服务器修改', revision: 6, artifacts: [receipt] }),
    )
    await session.artifacts.register({
      ...receipt,
      kind: 'SAMPLE_INPUT',
      file: new File([], 'sample.in'),
    })

    expect(session.artifacts.registeredId.value).toBe('300')
    expect(session.editor.detail.value?.revision).toBe(6)
    expect(session.editor.form.title).toBe('')
    expect(session.artifacts.disabled.value).toBe(true)
    expect(storage.size).toBe(1)
    session.editor.form.title = '修正后的本地输入'
    await session.editor.save()
    expect(session.review.conflict.value?.localRevision).toBe(4)
    expect(session.review.conflict.value?.server.revision).toBe(6)
    expect(history()).toEqual([
      'GET /api/v1/admin/problems/100',
      'GET /api/v1/auth/csrf',
      'POST /api/v1/admin/problems/100/draft/artifacts',
      'GET /api/v1/admin/problems/100',
    ])
  })

  describe('artifact maintenance', () => {
    const stored: ArtifactManifest = {
      artifactId: '300',
      kind: 'SAMPLE_INPUT',
      caseOrder: 1,
      displayOrder: 2,
      fileName: 'sample.in',
      byteSize: 3,
      contentDigest: 'a'.repeat(64),
    }
    const withArtifact: ProblemDetail = { ...draft, artifacts: [stored] }

    async function openWithArtifact() {
      const session = createSession()
      fetcher.mockResolvedValueOnce(envelope(withArtifact))
      await session.load(draft.id)
      return session
    }

    it('reads back the authoritative detail after a confirmed replacement', async () => {
      const session = await openWithArtifact()
      const replaced = { ...stored, contentDigest: 'b'.repeat(64), revision: 5 }
      fetcher
        .mockResolvedValueOnce(csrf())
        .mockResolvedValueOnce(envelope(replaced))
        .mockResolvedValueOnce(envelope({ ...withArtifact, revision: 5, artifacts: [replaced] }))

      await session.artifacts.replace('300', new File([], 'new.in'))

      expect(history()).toEqual([
        'GET /api/v1/admin/problems/100',
        'GET /api/v1/auth/csrf',
        'PUT /api/v1/admin/problems/100/draft/artifacts/300',
        'GET /api/v1/admin/problems/100',
      ])
      expect(session.artifacts.maintenanceMessage.value).toContain('替换文件已确认')
      expect(session.artifacts.maintenancePending.value).toBe(false)
      expect(session.editor.detail.value?.artifacts[0]?.contentDigest).toBe('b'.repeat(64))
      expect(session.editor.frozen.value).toBe(false)
    })

    it('routes a stale deletion through the shared conflict review', async () => {
      const session = await openWithArtifact()
      session.editor.form.title = '本地修改'
      const server = { ...withArtifact, revision: 5, title: '服务器修改', artifacts: [] }
      fetcher
        .mockResolvedValueOnce(csrf())
        .mockResolvedValueOnce(envelope({ ...withArtifact, revision: 5 }, 409, 40910))
        .mockResolvedValueOnce(envelope(server))

      await session.artifacts.remove('300')

      expect(session.review.conflict.value?.local).toMatchObject({ title: '本地修改' })
      expect(session.review.conflict.value?.server.revision).toBe(5)
      expect(session.artifacts.maintenanceMessage.value).toContain('本次维护被拒绝')
      expect(session.artifacts.disabled.value).toBe(true)
      expect(session.artifacts.maintenancePending.value).toBe(false)
      expect(history()).toEqual([
        'GET /api/v1/admin/problems/100',
        'GET /api/v1/auth/csrf',
        'DELETE /api/v1/admin/problems/100/draft/artifacts/300?expectedRevision=4',
        'GET /api/v1/admin/problems/100',
      ])
    })

    it('submits only changed orders with the revision confirmed by the readback', async () => {
      const session = await openWithArtifact()
      const updated = { ...stored, displayOrder: 7 }
      fetcher
        .mockResolvedValueOnce(csrf())
        .mockResolvedValueOnce(envelope({ artifacts: [updated], revision: 5 }))
        .mockResolvedValueOnce(envelope({ ...withArtifact, revision: 5, artifacts: [updated] }))

      await session.artifacts.reorder([{ artifactId: '300', displayOrder: 7 }])

      expect(fetcher).toHaveBeenCalledWith(
        '/api/v1/admin/problems/100/draft/artifacts',
        expect.objectContaining({
          method: 'PATCH',
          body: JSON.stringify({
            expectedRevision: 4,
            items: [{ artifactId: '300', displayOrder: 7 }],
          }),
        }),
      )
      expect(session.editor.detail.value?.artifacts[0]?.displayOrder).toBe(7)
      expect(session.artifacts.maintenanceMessage.value).toContain('调整展示顺序已确认')
    })

    it('refuses duplicate ids before any write', async () => {
      const session = await openWithArtifact()
      await session.artifacts.reorder([
        { artifactId: '300', displayOrder: 3 },
        { artifactId: '300', displayOrder: 4 },
      ])
      expect(session.artifacts.maintenanceMessage.value).toContain('重复')
      expect(history()).toEqual(['GET /api/v1/admin/problems/100'])
    })

    it('refreshes the CSRF token and keeps the form after 40301', async () => {
      const session = await openWithArtifact()
      session.editor.form.title = '本地修改'
      fetcher
        .mockResolvedValueOnce(csrf())
        .mockResolvedValueOnce(envelope(null, 403, 40301))
        .mockResolvedValueOnce(envelope({ headerName: 'X-CSRF-TOKEN', token: 'fresh' }))

      await session.artifacts.remove('300')

      expect(session.artifacts.maintenanceMessage.value).toContain('安全凭据已更新')
      expect(session.artifacts.maintenancePending.value).toBe(false)
      expect(session.editor.form.title).toBe('本地修改')
      expect(
        history().filter((request) => request.startsWith('GET /api/v1/admin/problems/')),
      ).toHaveLength(1)
    })

    it('keeps an unusable receipt pending and only retries the read', async () => {
      const session = await openWithArtifact()
      fetcher
        .mockResolvedValueOnce(csrf())
        .mockResolvedValueOnce(envelope({ ...stored, revision: '5' }))
      fetcher.mockRejectedValueOnce(new Error('readback unavailable'))

      await session.artifacts.replace('300', new File([], 'new.in'))

      expect(session.artifacts.maintenancePending.value).toBe(true)
      expect(session.editor.frozen.value).toBe(true)
      expect(session.artifacts.maintenanceMessage.value).toContain('维护结果待确认')
      fetcher.mockResolvedValueOnce(envelope(withArtifact))
      await session.artifacts.recheckMaintenance()

      expect(session.artifacts.maintenancePending.value).toBe(false)
      expect(session.artifacts.maintenanceMessage.value).toContain('未显示本次替换文件生效')
      expect(history().filter((request) => request.startsWith('PUT '))).toHaveLength(1)
      expect(
        history().filter((request) => request.startsWith('GET /api/v1/admin/problems/')),
      ).toHaveLength(3)
    })

    it('reports an expired login without replaying or reading back', async () => {
      const session = await openWithArtifact()
      session.editor.form.title = '本地修改'
      fetcher.mockResolvedValueOnce(csrf()).mockResolvedValueOnce(envelope(null, 401, 40100))

      await session.artifacts.remove('300')

      expect(session.recovery.authLost.value).toBe(true)
      expect(session.artifacts.maintenanceMessage.value).toContain('登录已失效')
      expect(session.editor.form.title).toBe('本地修改')
      expect(
        history().filter((request) => request.startsWith('GET /api/v1/admin/problems/')),
      ).toHaveLength(1)
    })
  })
})
