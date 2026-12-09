import { describe, expect, it } from 'vitest'
import {
  deleteBlockedReason,
  isDraftReadOnly,
  problemStatusTag,
  publicationFailure,
  publicationGate,
  publicationPrerequisites,
  publicationSuccessMessage,
  publishedReadOnlyNote,
  withdrawBlockedReason,
  withdrawalSuccessMessage,
} from './publication'
import type { PublicationView, ValidationStatusDetail } from '@/types/api'

const digest = 'a'.repeat(64)

function validation(overrides: Partial<ValidationStatusDetail> = {}): ValidationStatusDetail {
  return {
    status: 'PASSED',
    roundId: '789',
    draftRevision: 3,
    contentDigest: digest,
    language: 'JAVA_21',
    environmentId: 'java-21-local',
    startedAt: null,
    finishedAt: null,
    resultSummary: null,
    failureReason: null,
    ...overrides,
  }
}

function view(overrides: Partial<PublicationView> = {}): PublicationView {
  return {
    id: '123',
    problemNo: 1000,
    problemStatus: 'PUBLISHED',
    repeated: false,
    version: {
      versionId: '456',
      versionNo: 1,
      draftRevision: 3,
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

const ready = {
  revision: 3,
  validation: validation(),
  hasProgram: true,
  environmentId: 'java-21-local',
  status: 'DRAFT' as const,
  dirty: false,
  frozen: false,
  busy: false,
}

describe('publish prerequisites', () => {
  it('accepts a passed round recorded for the current revision', () => {
    const items = publicationPrerequisites(ready)
    expect(items.map((item) => [item.key, item.met])).toEqual([
      ['validation', true],
      ['program', true],
      ['environment', true],
    ])
  })

  it('rejects a pass recorded for another revision and names both revisions', () => {
    const validationItem = publicationPrerequisites({
      ...ready,
      validation: validation({ draftRevision: 2 }),
    })[0]
    expect(validationItem).toMatchObject({ key: 'validation', met: false })
    expect(validationItem?.detail).toContain('r2')
    expect(validationItem?.detail).toContain('r3')
  })

  it('rejects unknown, running, failed and invalidated rounds with distinct wording', () => {
    const detailFor = (value: ValidationStatusDetail | null) =>
      publicationPrerequisites({ ...ready, validation: value })[0]?.detail ?? ''
    expect(detailFor(null)).toContain('尚未读取')
    expect(detailFor(validation({ status: 'UNVERIFIED', draftRevision: null }))).toContain(
      '未验证',
    )
    expect(detailFor(validation({ status: 'RUNNING' }))).toContain('校验中')
    expect(detailFor(validation({ status: 'FAILED' }))).toContain('校验失败')
    expect(detailFor(validation({ status: 'INVALIDATED' }))).toContain('已失效')
  })

  it('rejects a missing program and a missing environment id by name', () => {
    const items = publicationPrerequisites({
      ...ready,
      hasProgram: false,
      environmentId: '',
    })
    expect(items[1]).toMatchObject({ key: 'program', met: false })
    expect(items[1]?.detail).toContain('Java 21 校验程序')
    expect(items[2]).toMatchObject({ key: 'environment', met: false })
    expect(items[2]?.detail).toContain('环境标识')
  })
})

describe('publish gate', () => {
  it('allows publishing only when every prerequisite holds and nothing is dirty', () => {
    expect(publicationGate(ready)).toMatchObject({ canPublish: true, blockers: [] })
  })

  it('lists one blocker per unmet prerequisite', () => {
    const gate = publicationGate({
      ...ready,
      validation: null,
      hasProgram: false,
      environmentId: '',
    })
    expect(gate.canPublish).toBe(false)
    expect(gate.blockers).toHaveLength(3)
    expect(gate.blockers.join(' ')).toContain('校验通过的轮次')
    expect(gate.blockers.join(' ')).toContain('Java 21 校验程序')
    expect(gate.blockers.join(' ')).toContain('校验环境标识')
  })

  it('refuses to publish unsaved input, a published problem and a frozen editor', () => {
    expect(publicationGate({ ...ready, dirty: true }).blockers[0]).toContain('先保存草稿')
    expect(publicationGate({ ...ready, status: 'PUBLISHED' }).blockers[0]).toContain('先下架')
    expect(publicationGate({ ...ready, status: 'DELETED' }).canPublish).toBe(false)
    expect(publicationGate({ ...ready, frozen: true }).canPublish).toBe(false)
    expect(publicationGate({ ...ready, busy: true }).canPublish).toBe(false)
  })

  it('offers withdrawal only for a served problem', () => {
    expect(publicationGate({ ...ready, status: 'PUBLISHED' }).canWithdraw).toBe(true)
    expect(publicationGate({ ...ready, status: 'DRAFT' }).canWithdraw).toBe(false)
    expect(publicationGate({ ...ready, status: 'PUBLISHED', busy: true }).canWithdraw).toBe(false)
  })
})

describe('publish failures', () => {
  const context = { currentRevision: 5, localRevision: 3, environmentId: 'java-21-local' }

  it('asks for a reload on REVISION_CHANGED and keeps the local revision in the message', () => {
    const failure = publicationFailure('REVISION_CHANGED', context)
    expect(failure.action).toBe('reload-draft')
    expect(failure.detail).toContain('r3')
    expect(failure.detail).toContain('r5')
    expect(failure.detail).toContain('当前输入已保留')
  })

  it('asks for a reload on CONTENT_CHANGED without claiming the revision moved', () => {
    const failure = publicationFailure('CONTENT_CHANGED', context)
    expect(failure.action).toBe('reload-draft')
    expect(failure.title).toContain('内容')
    expect(failure.detail).toContain('指纹')
  })

  it('points at the validation block for a missing pass and for an environment mismatch', () => {
    expect(publicationFailure('VALIDATION_NOT_PASSED', context).action).toBe('goto-validation')
    const mismatch = publicationFailure('ENVIRONMENT_MISMATCH', context)
    expect(mismatch.action).toBe('goto-validation')
    expect(mismatch.detail).toContain('java-21-local')
  })

  it('asks to withdraw first when the problem is already served', () => {
    const failure = publicationFailure('ALREADY_PUBLISHED', context)
    expect(failure.action).toBe('withdraw-first')
    expect(failure.detail).toContain('先下架')
  })
})

describe('success wording', () => {
  it('treats repeated=true as success but says no new version was created', () => {
    const message = publicationSuccessMessage(view({ repeated: true }))
    expect(message).toContain('已是当前发布版本')
    expect(message).toContain('V1')
    expect(message).toContain('没有产生新版本')
  })

  it('reports the new version number on a first publish', () => {
    expect(publicationSuccessMessage(view({ repeated: false }))).toContain('已发布为版本 V1')
  })

  it('reports withdrawal and repeated withdrawal separately', () => {
    const withdrawn = view({
      problemStatus: 'DRAFT',
      version: { ...view().version!, status: 'WITHDRAWN', withdrawnAt: '2026-12-09T11:00:00Z' },
    })
    expect(withdrawalSuccessMessage(withdrawn)).toContain('已下架')
    expect(withdrawalSuccessMessage({ ...withdrawn, repeated: true })).toContain('已处于未发布状态')
  })
})

describe('status tags and destructive actions', () => {
  it('distinguishes a withdrawn draft from a never-published draft', () => {
    expect(problemStatusTag('DRAFT', false)).toMatchObject({ tone: 'draft', label: '草稿' })
    expect(problemStatusTag('DRAFT', true)).toMatchObject({ tone: 'withdrawn', label: '已下架' })
    expect(problemStatusTag('PUBLISHED', true)).toMatchObject({ tone: 'published', label: '已发布' })
    expect(problemStatusTag('DELETED', true)).toMatchObject({ tone: 'deleted', label: '已删除' })
    // 列表接口不返回 everPublished，草稿标签必须自己说明这层歧义。
    expect(problemStatusTag('DRAFT', false).note).toContain('已下架')
  })

  it('only allows deletion of a draft and explains the withdrawal requirement', () => {
    expect(deleteBlockedReason('DRAFT')).toBeNull()
    expect(deleteBlockedReason('PUBLISHED')).toBe('已发布的题目需要先下架才能删除。')
    expect(deleteBlockedReason('DELETED')).not.toBeNull()
  })

  it('only allows withdrawal of a published problem', () => {
    expect(withdrawBlockedReason('PUBLISHED')).toBeNull()
    expect(withdrawBlockedReason('DRAFT')).toContain('无需下架')
    expect(withdrawBlockedReason('DELETED')).toContain('无法下架')
  })

  it('treats a published problem as read-only and says why', () => {
    expect(isDraftReadOnly('PUBLISHED')).toBe(true)
    expect(isDraftReadOnly('DRAFT')).toBe(false)
    expect(publishedReadOnlyNote('PUBLISHED')).toContain('先下架')
    expect(publishedReadOnlyNote('DRAFT')).toBeNull()
  })
})