import type {
  PublicationConflict,
  PublicationGateReason,
  PublicationVersion,
  PublicationView,
} from '@/types/api'

// 雪花 long 以十进制字符串传输；解析成 number 会丢精度，因此只校验形状。
function isSnowflake(value: unknown): boolean {
  return typeof value === 'string' && /^[1-9]\d*$/.test(value)
}

function isRevision(value: unknown): value is number {
  return typeof value === 'number' && Number.isSafeInteger(value) && value >= 0
}

function isNullableTimestamp(value: unknown): boolean {
  return value === null || value === undefined || typeof value === 'string'
}

const versionStatuses: readonly string[] = ['PUBLISHED', 'WITHDRAWN']

export function isPublicationVersion(value: unknown): value is PublicationVersion {
  const version = value as Partial<PublicationVersion> | null
  return (
    !!version &&
    typeof version === 'object' &&
    isSnowflake(version.versionId) &&
    Number.isSafeInteger(version.versionNo) &&
    (version.versionNo ?? 0) >= 1 &&
    isRevision(version.draftRevision) &&
    typeof version.contentDigest === 'string' &&
    /^[a-f0-9]{64}$/.test(version.contentDigest) &&
    version.language === 'JAVA_21' &&
    typeof version.environmentId === 'string' &&
    version.environmentId.length > 0 &&
    isSnowflake(version.validationRoundId) &&
    typeof version.status === 'string' &&
    versionStatuses.includes(version.status) &&
    isNullableTimestamp(version.publishedAt) &&
    isNullableTimestamp(version.withdrawnAt)
  )
}

/**
 * 发布状态回执。`version` 为 null 是合法状态（从未发布或已下架），
 * 但「status=PUBLISHED 却没有版本」不可能成立，按响应格式异常处理。
 */
export function isPublicationView(value: unknown): value is PublicationView {
  const view = value as Partial<PublicationView> | null
  if (
    !view ||
    typeof view !== 'object' ||
    !isSnowflake(view.id) ||
    !Number.isSafeInteger(view.problemNo) ||
    (view.problemNo ?? 0) < 1 ||
    (view.problemStatus !== 'DRAFT' && view.problemStatus !== 'PUBLISHED') ||
    typeof view.repeated !== 'boolean'
  )
    return false
  if (view.version === null || view.version === undefined)
    return view.problemStatus === 'DRAFT' && view.repeated === false
  return isPublicationVersion(view.version)
}

const gateReasons: readonly string[] = [
  'REVISION_CHANGED',
  'ENVIRONMENT_MISMATCH',
  'CONTENT_CHANGED',
  'VALIDATION_NOT_PASSED',
  'ALREADY_PUBLISHED',
]

export function isPublicationConflict(value: unknown): value is PublicationConflict {
  const conflict = value as Partial<PublicationConflict> | null
  return (
    !!conflict &&
    typeof conflict === 'object' &&
    typeof conflict.reason === 'string' &&
    gateReasons.includes(conflict.reason) &&
    isRevision(conflict.currentRevision) &&
    typeof conflict.currentContentDigest === 'string'
  )
}

export function isPublicationGateReason(value: unknown): value is PublicationGateReason {
  return typeof value === 'string' && gateReasons.includes(value)
}
