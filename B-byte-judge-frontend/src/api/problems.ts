import { ApiError, request } from '@/api/http'
import { isProblemDetail, isUploadReceipt, type ArtifactUploadReceipt } from '@/api/problem-payload'
import type { ProblemDetail, ProblemPage } from '@/types/api'

export interface ProblemQuery {
  title?: string
  difficulty?: string
  includeDeleted?: boolean
  pageNum: number
  pageSize: number
}

export interface CreateProblemResult {
  id: string
  draftId: string
  problemNo: number
  revision: number
}

export function listProblems(query: ProblemQuery): Promise<ProblemPage> {
  const params = new URLSearchParams({
    pageNum: String(query.pageNum),
    pageSize: String(query.pageSize),
  })
  if (query.title) params.set('title', query.title)
  if (query.difficulty) params.set('difficulty', query.difficulty)
  if (query.includeDeleted) params.set('includeDeleted', 'true')
  return request<ProblemPage>(`/admin/problems?${params}`)
}

export function getProblem(id: string, signal?: AbortSignal): Promise<ProblemDetail> {
  return request(`/admin/problems/${id}`, { signal }, isProblemDetail)
}

export type DraftFields = Pick<
  ProblemDetail,
  | 'title'
  | 'statement'
  | 'inputDescription'
  | 'outputDescription'
  | 'difficulty'
  | 'tags'
  | 'timeLimitCpuMs'
  | 'timeLimitWallMs'
  | 'memoryLimitMiB'
>

export async function saveProblem(
  id: string,
  fields: DraftFields,
  expectedRevision: number,
  headers: Record<string, string>,
): Promise<ProblemDetail> {
  return request(
    `/admin/problems/${id}/draft`,
    { method: 'PATCH', body: { ...fields, expectedRevision }, headers },
    isProblemDetail,
  )
}

export function draftConflictDetail(error: unknown): ProblemDetail | null {
  if (
    error instanceof ApiError &&
    error.status === 409 &&
    error.code === 40910 &&
    isProblemDetail(error.data)
  ) {
    return error.data
  }
  return null
}

export type ArtifactKind = 'SAMPLE_INPUT' | 'SAMPLE_OUTPUT' | 'HIDDEN_INPUT' | 'HIDDEN_OUTPUT'

export interface ArtifactUpload {
  file: File
  kind: ArtifactKind
  caseOrder: number
  displayOrder: number
}

export function uploadArtifact(
  id: string,
  upload: ArtifactUpload,
  expectedRevision: number,
  headers: Record<string, string>,
): Promise<ArtifactUploadReceipt> {
  const body = new FormData()
  body.set('file', upload.file)
  body.set('kind', upload.kind)
  body.set('caseOrder', String(upload.caseOrder))
  body.set('displayOrder', String(upload.displayOrder))
  body.set('expectedRevision', String(expectedRevision))
  return request(
    `/admin/problems/${id}/draft/artifacts`,
    { method: 'POST', body, headers, signal: AbortSignal.timeout(30000) },
    isUploadReceipt,
  )
}

export async function createProblem(
  title: string,
  headers: Record<string, string>,
): Promise<CreateProblemResult> {
  return request<CreateProblemResult>('/admin/problems', {
    method: 'POST',
    body: { title },
    headers,
  })
}

export function deleteProblem(
  id: string,
  expectedRevision: number,
  headers: Record<string, string>,
): Promise<unknown> {
  return request(`/admin/problems/${id}?expectedRevision=${expectedRevision}`, {
    method: 'DELETE',
    headers,
  })
}
