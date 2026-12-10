import { beforeEach, describe, expect, it } from 'vitest'
import { clearDrafts, loadDraft, saveDraft } from '@/lib/draft-cache'
import type { DraftScope } from '@/lib/draft-cache'

const scope: DraftScope = {
  owner: 'user1',
  context: 'practice',
  problemId: '10',
  versionId: '99',
  language: 'JAVA_21',
}

describe('draft cache isolation (UX-03)', () => {
  beforeEach(() => {
    sessionStorage.clear()
  })

  it('round-trips a draft and separates scopes', () => {
    expect(saveDraft(scope, 'class Main {}', '2026-01-01')).toBe(true)
    expect(loadDraft(scope)).toEqual({ source: 'class Main {}', updatedAt: '2026-01-01' })
    expect(loadDraft({ ...scope, owner: 'user2' })).toBeNull()
    expect(loadDraft({ ...scope, versionId: '100' })).toBeNull()
    expect(loadDraft({ ...scope, language: 'PYTHON' })).toBeNull()
    expect(loadDraft({ ...scope, context: 'contest:1' })).toBeNull()
    expect(loadDraft({ ...scope, problemId: '11' })).toBeNull()
  })

  it('clears only matching scopes', () => {
    saveDraft(scope, 'one', 't1')
    saveDraft({ ...scope, owner: 'guest' }, 'guest', 't1')
    clearDrafts((s) => s.owner === 'user1')
    expect(loadDraft(scope)).toBeNull()
    expect(loadDraft({ ...scope, owner: 'guest' })).not.toBeNull()
  })

  it('treats corrupt records as absent', () => {
    sessionStorage.setItem(
      'bj-c-draft:user1:practice:10:99:JAVA_21',
      '{not valid json',
    )
    expect(loadDraft(scope)).toBeNull()
  })
})
