import { request } from '@/api/http'
import {
  isProblemDetail,
  isProblemNavigation,
  isProblemPage,
  queryString,
} from '@/api/payload'
import type {
  Page,
  ProblemDetail,
  ProblemNavigation,
  ProblemQuery,
  ProblemSummary,
} from '@/types/api'

export function getProblems(
  query: ProblemQuery,
  signal?: AbortSignal,
): Promise<Page<ProblemSummary>> {
  return request(`/problems${queryString(query)}`, { signal }, isProblemPage)
}

export function getProblem(id: string, signal?: AbortSignal): Promise<ProblemDetail> {
  return request(`/problems/${encodeURIComponent(id)}`, { signal }, isProblemDetail)
}

export function getNavigation(
  id: string,
  signal?: AbortSignal,
): Promise<ProblemNavigation> {
  return request(
    `/problems/${encodeURIComponent(id)}/navigation`,
    { signal },
    isProblemNavigation,
  )
}
