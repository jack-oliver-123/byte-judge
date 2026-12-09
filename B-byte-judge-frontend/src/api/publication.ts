import { request } from '@/api/http'
import { isPublicationConflict, isPublicationView } from '@/api/publication-payload'
import { ApiCode, hasApiCode } from '@/lib/error-action'
import type {
  PublicationConflict,
  PublicationView,
  ValidationLanguage,
} from '@/types/api'

export interface PublishProblemInput {
  expectedRevision: number
  language: ValidationLanguage
  environmentId: string
}

export function getPublication(id: string, signal?: AbortSignal): Promise<PublicationView> {
  return request(`/admin/problems/${id}/publication`, { signal }, isPublicationView)
}

export function publishProblem(
  id: string,
  input: PublishProblemInput,
  headers: Record<string, string>,
): Promise<PublicationView> {
  return request(
    `/admin/problems/${id}/publication`,
    { method: 'POST', body: input, headers },
    isPublicationView,
  )
}

export function withdrawProblem(
  id: string,
  expectedRevision: number,
  headers: Record<string, string>,
): Promise<PublicationView> {
  return request(
    `/admin/problems/${id}/publication/withdrawal`,
    { method: 'POST', body: { expectedRevision }, headers },
    isPublicationView,
  )
}

/**
 * 409/40910 的闸门拒绝详情。与草稿的修订冲突共用同一个业务码，
 * 因此必须同时核对 data 形状，否则会把别的 409 当成发布闸门。
 */
export function publicationConflict(error: unknown): PublicationConflict | null {
  if (!hasApiCode(error, ApiCode.RevisionConflict)) return null
  if (error.status !== 409) return null
  return isPublicationConflict(error.data) ? error.data : null
}
