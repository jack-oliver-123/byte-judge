import { describe, expect, it } from 'vitest'

import {
  baselineAfterMerge,
  formSignature,
  reconcile,
  reconcileCacheRevision,
} from '@/lib/conflict'
import { emptyForm, fieldsFromForm, type DraftForm } from '@/lib/problem-fields'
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
    programs: [],
    ...overrides,
  }
}

function form(overrides: Partial<DraftForm> = {}): DraftForm {
  return { ...emptyForm(), title: '两数之和', ...overrides }
}

const identity = { id: 'problem-1', draftId: 'draft-1' }

describe('reconcile', () => {
  it('accepts a save response that advanced the revision', () => {
    const response = detail({ revision: 5 })
    const outcome = reconcile(4, response, identity)
    expect(outcome).toEqual({ kind: 'accepted', detail: response })
  })

  it('treats an unadvanced revision as stale', () => {
    const same = detail({ revision: 4 })
    expect(reconcile(4, same, identity)).toEqual({ kind: 'stale', detail: same })
    const older = detail({ revision: 3 })
    expect(reconcile(4, older, identity)).toEqual({ kind: 'stale', detail: older })
  })

  it('reports an unknown outcome when no validated draft detail is available', () => {
    expect(reconcile(4, null, identity)).toEqual({ kind: 'unknown' })
  })

  it('rejects a payload for another draft', () => {
    expect(reconcile(4, detail({ revision: 9, id: 'problem-2' }), identity)).toEqual({
      kind: 'unknown',
    })
    expect(reconcile(4, detail({ revision: 9, draftId: 'draft-2' }), identity)).toEqual({
      kind: 'unknown',
    })
  })

  it('uses the revision rule alone when no identity is expected', () => {
    expect(reconcile(4, detail({ revision: 9, id: 'problem-2' }))).toEqual({
      kind: 'accepted',
      detail: detail({ revision: 9, id: 'problem-2' }),
    })
    expect(reconcile(4, detail({ revision: 4, draftId: 'draft-2' })).kind).toBe('stale')
    expect(reconcile(4, null).kind).toBe('unknown')
  })
})

describe('baselineAfterMerge', () => {
  it('uses the merged form when the merge matched the server', () => {
    const merged = form({ statement: '合并后的题面' })
    const installed = form({ statement: '服务器题面' })
    expect(baselineAfterMerge(true, merged, installed)).toBe(formSignature(merged))
    expect(baselineAfterMerge(true, merged, installed)).not.toBe(formSignature(installed))
  })

  it('falls back to the installed server form when the merge differs', () => {
    const merged = form({ statement: '合并后的题面' })
    const installed = form({ statement: '服务器题面' })
    expect(baselineAfterMerge(false, merged, installed)).toBe(formSignature(installed))
    expect(baselineAfterMerge(false, merged, installed)).not.toBe(formSignature(merged))
  })

  it('compares validated fields rather than raw form text', () => {
    const padded = form({ title: '  两数之和  ' })
    expect(formSignature(padded)).toBe(formSignature(form()))
    expect(formSignature(form())).toBe(JSON.stringify(fieldsFromForm(form()).fields))
    expect(baselineAfterMerge(true, padded, form())).toBe(baselineAfterMerge(true, form(), padded))
  })

  it('keeps the raw form when the fields do not validate', () => {
    const invalid = form({ title: '' })
    expect(fieldsFromForm(invalid).fields).toBeNull()
    expect(baselineAfterMerge(true, invalid, form())).toBe(JSON.stringify(invalid))
    expect(baselineAfterMerge(false, invalid, form())).toBe(formSignature(form()))
  })
})

describe('reconcileCacheRevision', () => {
  it('shares the reconcile judge for a stale cache mount', () => {
    const server = detail({ revision: 5 })
    expect(reconcileCacheRevision(4, server, identity)).toEqual({
      kind: 'accepted',
      detail: server,
    })
    expect(reconcileCacheRevision(5, server, identity)).toEqual({ kind: 'stale', detail: server })
  })

  it('rejects a cache mount whose server detail has another identity', () => {
    expect(
      reconcileCacheRevision(4, detail({ revision: 5, draftId: 'draft-2' }), identity),
    ).toEqual({
      kind: 'unknown',
    })
  })
})
