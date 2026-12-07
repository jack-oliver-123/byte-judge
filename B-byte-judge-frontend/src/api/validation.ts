import { request } from '@/api/http'
import type {
  ValidationCaseListView,
  ValidationCaseResult,
  ValidationInvalidationView,
  ValidationRoundDetail,
  ValidationStartRequest,
  ValidationStartResult,
  ValidationStatusDetail,
} from '@/types/api'

const roundStatuses: readonly string[] = ['RUNNING', 'PASSED', 'FAILED', 'INVALIDATED']
const validationStatuses: readonly string[] = [...roundStatuses, 'UNVERIFIED']
const artifactKinds: readonly string[] = [
  'SAMPLE_INPUT',
  'SAMPLE_OUTPUT',
  'HIDDEN_INPUT',
  'HIDDEN_OUTPUT',
]
const verdicts: readonly string[] = ['AC', 'WA', 'CE', 'TLE', 'MLE', 'OLE', 'RE', 'SE']

function isRoundId(value: unknown): boolean {
  return (
    (typeof value === 'string' && value.length > 0) ||
    (typeof value === 'number' && Number.isSafeInteger(value) && value >= 0)
  )
}

function isRevision(value: unknown): value is number {
  return typeof value === 'number' && Number.isSafeInteger(value) && value >= 0
}

function isNullableText(value: unknown): boolean {
  return value === null || value === undefined || typeof value === 'string'
}

function hasNullableDetailFields(value: Partial<ValidationStatusDetail>): boolean {
  return (
    isNullableText(value.contentDigest) &&
    isNullableText(value.language) &&
    isNullableText(value.environmentId) &&
    isNullableText(value.startedAt) &&
    isNullableText(value.finishedAt) &&
    isNullableText(value.resultSummary) &&
    isNullableText(value.failureReason)
  )
}

function isValidationStart(value: unknown): value is ValidationStartResult {
  const round = value as Partial<ValidationStartResult> | null
  return (
    !!round &&
    typeof round.status === 'string' &&
    roundStatuses.includes(round.status) &&
    isRoundId(round.roundId) &&
    isRevision(round.draftRevision) &&
    typeof round.contentDigest === 'string' &&
    hasNullableDetailFields(round)
  )
}

function isValidationStatus(value: unknown): value is ValidationStatusDetail {
  const status = value as Partial<ValidationStatusDetail> | null
  if (
    !status ||
    typeof status.status !== 'string' ||
    !validationStatuses.includes(status.status) ||
    !hasNullableDetailFields(status)
  )
    return false
  if (status.status !== 'UNVERIFIED') return isValidationStart(status)
  return (
    (status.roundId === null || status.roundId === undefined) &&
    (status.draftRevision === null || status.draftRevision === undefined || isRevision(status.draftRevision))
  )
}

function isValidationRound(value: unknown): value is ValidationRoundDetail {
  return (
    isValidationStatus(value) &&
    value.status !== 'UNVERIFIED' &&
    isRoundId(value.roundId) &&
    isRevision(value.draftRevision) &&
    typeof value.contentDigest === 'string' &&
    typeof value.language === 'string' &&
    typeof value.environmentId === 'string'
  )
}

function isValidationCase(value: unknown): value is ValidationCaseResult {
  const item = value as Partial<ValidationCaseResult> | null
  return (
    !!item &&
    Number.isSafeInteger(item.caseNo) &&
    typeof item.kind === 'string' &&
    artifactKinds.includes(item.kind) &&
    Number.isSafeInteger(item.caseOrder) &&
    Number.isSafeInteger(item.displayOrder) &&
    typeof item.artifactDigest === 'string' &&
    (item.verdict === null || item.verdict === undefined || verdicts.includes(item.verdict)) &&
    isNullableText(item.evidenceSummary) &&
    isNullableText(item.failureReason)
  )
}

function isValidationCaseListView(value: unknown): value is ValidationCaseListView {
  const view = value as Partial<ValidationCaseListView> | null
  return !!view && Array.isArray(view.cases) && view.cases.every(isValidationCase)
}

function isValidationInvalidation(value: unknown): value is ValidationInvalidationView {
  const view = value as Partial<ValidationInvalidationView> | null
  return (
    !!view &&
    typeof view.invalidated === 'boolean' &&
    (view.roundId === null || view.roundId === undefined || isRoundId(view.roundId)) &&
    isNullableText(view.reason) &&
    isNullableText(view.occurredAt)
  )
}

export function startValidation(
  id: string,
  input: ValidationStartRequest,
  headers: Record<string, string>,
): Promise<ValidationStartResult> {
  return request(
    `/admin/problems/${id}/validation`,
    { method: 'POST', body: input, headers },
    isValidationStart,
  )
}

export function getLatestValidation(
  id: string,
  signal?: AbortSignal,
): Promise<ValidationStatusDetail> {
  return request(`/admin/problems/${id}/validation/latest`, { signal }, isValidationStatus)
}

export function getValidationRound(
  id: string,
  roundId: string | number,
  signal?: AbortSignal,
): Promise<ValidationRoundDetail> {
  return request(
    `/admin/problems/${id}/validation/rounds/${encodeURIComponent(roundId)}`,
    { signal },
    isValidationRound,
  )
}

export async function getValidationCases(
  id: string,
  roundId: string | number,
  signal?: AbortSignal,
): Promise<ValidationCaseResult[]> {
  const view = await request(
    `/admin/problems/${id}/validation/rounds/${encodeURIComponent(roundId)}/cases`,
    { signal },
    isValidationCaseListView,
  )
  return view.cases
}

export function getValidationInvalidation(
  id: string,
  signal?: AbortSignal,
): Promise<ValidationInvalidationView> {
  return request(
    `/admin/problems/${id}/validation/invalidation`,
    { signal },
    isValidationInvalidation,
  )
}
