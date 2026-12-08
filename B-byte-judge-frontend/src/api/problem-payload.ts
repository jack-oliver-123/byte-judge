import type { ArtifactManifest, ProblemDetail, ProblemPage, ProblemSummary } from '@/types/api'
import { isProblemDifficulty } from '@/lib/problem-options'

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
    (problem.status === 'DRAFT' || problem.status === 'DELETED') &&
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
    detail.artifacts.every(isArtifactManifest)
  )
}
