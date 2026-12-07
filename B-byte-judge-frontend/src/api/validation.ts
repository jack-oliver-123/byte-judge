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
  roundId: string | number,
  signal?: AbortSignal,
): Promise<ValidationRoundDetail> {
  return request<ValidationRoundDetail>(
    `/admin/problems/${id}/validation/rounds/${encodeURIComponent(roundId)}`,
    { signal },
  )
}

export async function getValidationCases(
  id: string,
  roundId: string | number,
  signal?: AbortSignal,
): Promise<ValidationCaseResult[]> {
  const view = await request<ValidationCaseListView>(
    `/admin/problems/${id}/validation/rounds/${encodeURIComponent(roundId)}/cases`,
    { signal },
  )
  return view.cases
}

export function getValidationInvalidation(
  id: string,
  signal?: AbortSignal,
): Promise<ValidationInvalidationView> {
  return request<ValidationInvalidationView>(`/admin/problems/${id}/validation/invalidation`, {
    signal,
  })
}
