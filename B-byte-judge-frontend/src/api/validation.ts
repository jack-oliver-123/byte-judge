import { request } from '@/api/http'
import type {
  ValidationCaseResult,
  ValidationRoundDetail,
  ValidationStartRequest,
  ValidationStartResult,
  ValidationStatusDetail,
} from '@/types/api'

export function startValidation(
  id: string,
  input: ValidationStartRequest,
  headers: Record<string, string>,
): Promise<ValidationStartResult> {
  return request<ValidationStartResult>(`/admin/problems/${id}/validation`, {
    method: 'POST',
    body: input,
    headers,
  })
}

export function getLatestValidation(
  id: string,
  signal?: AbortSignal,
): Promise<ValidationStatusDetail> {
  return request<ValidationStatusDetail>(`/admin/problems/${id}/validation/latest`, { signal })
}

export function getValidationRound(
  id: string,
  roundId: string,
  signal?: AbortSignal,
): Promise<ValidationRoundDetail> {
  return request<ValidationRoundDetail>(
    `/admin/problems/${id}/validation/rounds/${encodeURIComponent(roundId)}`,
    { signal },
  )
}

export function getValidationCases(
  id: string,
  roundId: string,
  signal?: AbortSignal,
): Promise<ValidationCaseResult[]> {
  return request<ValidationCaseResult[]>(
    `/admin/problems/${id}/validation/rounds/${encodeURIComponent(roundId)}/cases`,
    { signal },
  )
}

// D4 未冻结该响应的字段名，不定义专用类型、不解析 data，只确认接口可达。
export function getValidationInvalidation(id: string, signal?: AbortSignal): Promise<unknown> {
  return request<unknown>(`/admin/problems/${id}/validation/invalidation`, { signal })
}
