import type {
  ArtifactChangeReceipt,
  ArtifactDeletionReceipt,
  ArtifactManifest,
  ArtifactReorderReceipt,
  ProblemDetail,
  ProblemPage,
  ProblemSummary,
} from '@/types/api'
import { isArtifactKind, isProblemDifficulty } from '@/lib/problem-options'
import { MAX_ARTIFACT_BYTES, MAX_DISPLAY_ORDER } from '@/lib/artifact-maintenance'
import { isProgramList } from '@/api/program-payload'

type ProblemIdentity = Pick<ProblemSummary, 'id' | 'problemNo' | 'revision'>

export type CreateProblemResult = ProblemIdentity & { draftId: string }
export type DeleteProblemResult = ProblemIdentity & { status: 'DELETED' }
export type ArtifactUploadReceipt = Omit<ArtifactManifest, 'fileName'>

function hasProblemIdentity(value: unknown): value is ProblemIdentity {
  const problem = value as Partial<ProblemIdentity> | null
  return (
    !!problem &&
    typeof problem === 'object' &&
    typeof problem.id === 'string' &&
    Number.isSafeInteger(problem.problemNo) &&
    typeof problem.revision === 'number' &&
    Number.isSafeInteger(problem.revision) &&
    problem.revision >= 0
  )
}

export function isCreateProblemResult(value: unknown): value is CreateProblemResult {
  return hasProblemIdentity(value) && 'draftId' in value && typeof value.draftId === 'string'
}

export function isDeleteProblemResult(value: unknown): value is DeleteProblemResult {
  return hasProblemIdentity(value) && 'status' in value && value.status === 'DELETED'
}

function isProblemSummary(value: unknown): value is ProblemSummary {
  const problem = value as Partial<ProblemSummary> | null
  return (
    !!problem &&
    hasProblemIdentity(value) &&
    typeof problem.title === 'string' &&
    (problem.difficulty === null || isProblemDifficulty(problem.difficulty)) &&
    (problem.status === 'DRAFT' ||
      problem.status === 'PUBLISHED' ||
      problem.status === 'DELETED') &&
    (problem.createdAt === null || typeof problem.createdAt === 'string') &&
    (problem.updatedAt === null || typeof problem.updatedAt === 'string')
  )
}

export function isProblemPage(value: unknown): value is ProblemPage {
  const page = value as Partial<ProblemPage> | null
  return (
    !!page &&
    Array.isArray(page.items) &&
    page.items.every(isProblemSummary) &&
    typeof page.total === 'number' &&
    Number.isSafeInteger(page.total) &&
    page.total >= 0 &&
    typeof page.pageNum === 'number' &&
    Number.isSafeInteger(page.pageNum) &&
    page.pageNum > 0 &&
    typeof page.pageSize === 'number' &&
    Number.isSafeInteger(page.pageSize) &&
    page.pageSize > 0
  )
}

function hasArtifactFields(value: unknown): value is ArtifactUploadReceipt {
  const artifact = value as Partial<ArtifactUploadReceipt> | null
  return (
    !!artifact &&
    typeof artifact === 'object' &&
    typeof artifact.artifactId === 'string' &&
    typeof artifact.kind === 'string' &&
    typeof artifact.contentDigest === 'string' &&
    Number.isSafeInteger(artifact.caseOrder) &&
    Number.isSafeInteger(artifact.displayOrder) &&
    typeof artifact.byteSize === 'number' &&
    Number.isSafeInteger(artifact.byteSize) &&
    artifact.byteSize >= 0
  )
}

function isArtifactManifest(value: unknown): value is ArtifactManifest {
  return hasArtifactFields(value) && 'fileName' in value && typeof value.fileName === 'string'
}

export function isUploadReceipt(value: unknown): value is ArtifactUploadReceipt {
  return (
    hasArtifactFields(value) &&
    /^\d+$/.test(value.artifactId) &&
    /^[a-f0-9]{64}$/.test(value.contentDigest)
  )
}

export function isProblemDetail(value: unknown): value is ProblemDetail {
  const detail = value as Partial<ProblemDetail> | null
  return (
    !!detail &&
    isCreateProblemResult(value) &&
    typeof detail.title === 'string' &&
    ['statement', 'inputDescription', 'outputDescription'].every((key) => {
      const field = detail[key as 'statement']
      return field === null || field === undefined || typeof field === 'string'
    }) &&
    (detail.difficulty === null ||
      detail.difficulty === undefined ||
      isProblemDifficulty(detail.difficulty)) &&
    (detail.tags === null ||
      detail.tags === undefined ||
      (Array.isArray(detail.tags) && detail.tags.every((tag) => typeof tag === 'string'))) &&
    (['timeLimitCpuMs', 'timeLimitWallMs', 'memoryLimitMiB'] as const).every(
      (key) => detail[key] === null || Number.isSafeInteger(detail[key]),
    ) &&
    Array.isArray(detail.artifacts) &&
    detail.artifacts.every(isArtifactManifest) &&
    // 校验程序清单与测试数据清单同样严格：缺字段或字段格式不对都算读取失败，不当作空清单。
    isProgramList(detail.programs)
  )
}

function isArtifactId(value: unknown): value is string {
  // Artifact identifiers are Snowflake longs serialised as decimal strings. They exceed
  // Number.MAX_SAFE_INTEGER, so they must stay opaque strings instead of being parsed as numbers.
  return typeof value === 'string' && /^[1-9]\d*$/.test(value)
}

function isRevision(value: unknown): value is number {
  return typeof value === 'number' && Number.isSafeInteger(value) && value >= 0
}

function hasOnlyKeys(value: object, keys: readonly string[]): boolean {
  return Object.keys(value).length === keys.length && keys.every((key) => Object.hasOwn(value, key))
}

const manifestKeys = [
  'artifactId',
  'contentDigest',
  'byteSize',
  'fileName',
  'kind',
  'caseOrder',
  'displayOrder',
] as const

function hasManifestFields(value: unknown): value is ArtifactManifest {
  const artifact = value as Partial<ArtifactManifest> | null
  return (
    !!artifact &&
    typeof artifact === 'object' &&
    typeof artifact.artifactId === 'string' &&
    isArtifactId(artifact.artifactId) &&
    typeof artifact.contentDigest === 'string' &&
    /^[a-f0-9]{64}$/.test(artifact.contentDigest) &&
    typeof artifact.byteSize === 'number' &&
    Number.isSafeInteger(artifact.byteSize) &&
    artifact.byteSize >= 0 &&
    artifact.byteSize <= MAX_ARTIFACT_BYTES &&
    typeof artifact.fileName === 'string' &&
    isArtifactKind(artifact.kind) &&
    typeof artifact.caseOrder === 'number' &&
    Number.isSafeInteger(artifact.caseOrder) &&
    artifact.caseOrder >= 1 &&
    artifact.caseOrder <= 20 &&
    typeof artifact.displayOrder === 'number' &&
    Number.isSafeInteger(artifact.displayOrder) &&
    artifact.displayOrder >= 0 &&
    artifact.displayOrder <= MAX_DISPLAY_ORDER
  )
}

function isStrictManifest(value: unknown): value is ArtifactManifest {
  return hasManifestFields(value) && typeof value === 'object' && hasOnlyKeys(value, manifestKeys)
}

export function isReplaceReceipt(value: unknown): value is ArtifactChangeReceipt {
  return (
    hasManifestFields(value) &&
    typeof value === 'object' &&
    hasOnlyKeys(value, [...manifestKeys, 'revision']) &&
    isRevision((value as ArtifactChangeReceipt).revision)
  )
}

export function isDeleteReceipt(value: unknown): value is ArtifactDeletionReceipt {
  const receipt = value as Partial<ArtifactDeletionReceipt> | null
  return (
    !!receipt &&
    typeof receipt === 'object' &&
    hasOnlyKeys(receipt, ['artifactId', 'revision']) &&
    isArtifactId(receipt.artifactId) &&
    isRevision(receipt.revision)
  )
}

export function isReorderReceipt(value: unknown): value is ArtifactReorderReceipt {
  const receipt = value as Partial<ArtifactReorderReceipt> | null
  if (
    !receipt ||
    typeof receipt !== 'object' ||
    !hasOnlyKeys(receipt, ['artifacts', 'revision']) ||
    !Array.isArray(receipt.artifacts) ||
    receipt.artifacts.length === 0 ||
    !receipt.artifacts.every(isStrictManifest) ||
    !isRevision(receipt.revision)
  )
    return false
  const ids = receipt.artifacts.map((artifact) => artifact.artifactId)
  return new Set(ids).size === ids.length
}
