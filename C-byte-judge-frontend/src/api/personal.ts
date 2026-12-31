import { request } from '@/api/http'
import { isHistoricalProblem, isProblemDetail, isProblemPage, queryString } from '@/api/payload'
import { getNavigation } from '@/api/problems'
import type {
  HistoricalProblem,
  Page,
  ProblemDetail,
  ProblemNavigation,
  ProblemQuery,
  ProblemSummary,
} from '@/types/api'

export function getPersonalProblems(
  query: ProblemQuery,
  signal?: AbortSignal,
): Promise<Page<ProblemSummary>> {
  return request(`/problems${queryString(query)}`, { signal }, (v) => isProblemPage(v, true))
}

export function getPersonalProblem(id: string, signal?: AbortSignal): Promise<ProblemDetail> {
  return request(`/problems/${encodeURIComponent(id)}`, { signal }, (v) => isProblemDetail(v, true))
}

export function getPersonalNavigation(
  id: string,
  signal?: AbortSignal,
): Promise<ProblemNavigation> {
  return getNavigation(id, signal)
}

export function getHistoricalProblem(
  submissionId: string,
  signal?: AbortSignal,
): Promise<HistoricalProblem> {
  return request(
    `/submissions/${encodeURIComponent(submissionId)}/historical-problem`,
    { signal },
    isHistoricalProblem,
  )
}
