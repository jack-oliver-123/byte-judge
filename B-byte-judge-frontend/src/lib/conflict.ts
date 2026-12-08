import { fieldsFromForm, type DraftForm } from '@/lib/problem-fields'
import type { ProblemDetail } from '@/types/api'

type DraftIdentity = Pick<ProblemDetail, 'id' | 'draftId'>

export type ConflictOutcome =
  | { kind: 'accepted'; detail: ProblemDetail }
  | { kind: 'stale'; detail: ProblemDetail }
  | { kind: 'unknown' }

// A higher revision confirms a save response. Explicit conflicts and readbacks can use
// any valid detail allowed by their own revision rules. Pass the expected identity for write responses.
export function reconcile(
  localRevision: number,
  detail: ProblemDetail | null,
  expected?: DraftIdentity,
): ConflictOutcome {
  if (!detail || (expected && (detail.id !== expected.id || detail.draftId !== expected.draftId)))
    return { kind: 'unknown' }
  return detail.revision > localRevision ? { kind: 'accepted', detail } : { kind: 'stale', detail }
}

export function reconcileCacheRevision(
  localRevision: number,
  detail: ProblemDetail,
  expected: DraftIdentity,
): ConflictOutcome {
  return reconcile(localRevision, detail, expected)
}

export function formSignature(form: DraftForm): string {
  return JSON.stringify(fieldsFromForm(form).fields ?? form)
}

export function baselineAfterMerge(synced: boolean, form: DraftForm, installed: DraftForm): string {
  return formSignature(synced ? form : installed)
}
