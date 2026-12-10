import { csrfHeader, request } from '@/api/http'
import {
  isRunAccepted,
  isRunResult,
  isRoundList,
  isStatistics,
  isSubmissionAccepted,
  isSubmissionDetail,
  isSubmissionPage,
  queryString,
} from '@/api/payload'
import type {
  Page,
  RunAccepted,
  RunResult,
  Statistics,
  SubmissionAccepted,
  SubmissionDetail,
  SubmissionQuery,
  SubmissionRound,
  SubmissionSummary,
} from '@/types/api'

const LANGUAGE = 'JAVA_21'
const CONTEXT = 'PRACTICE'

export function getSubmissions(
  query: SubmissionQuery,
  signal?: AbortSignal,
): Promise<Page<SubmissionSummary>> {
  return request(`/submissions${queryString(query)}`, { signal }, isSubmissionPage)
}

export function getSubmission(id: string, signal?: AbortSignal): Promise<SubmissionDetail> {
  return request(`/submissions/${encodeURIComponent(id)}`, { signal }, isSubmissionDetail)
}

export function getSubmissionRounds(
  id: string,
  signal?: AbortSignal,
): Promise<SubmissionRound[]> {
  return request(
    `/submissions/${encodeURIComponent(id)}/rounds`,
    { signal },
    isRoundList,
  )
}

export function getStatistics(signal?: AbortSignal): Promise<Statistics> {
  return request('/me/statistics', { signal }, isStatistics)
}

export interface SubmitRequest {
  problemId: string
  readVersionId: string
  environmentId: string
  source: string
  requestKey: string
}

export async function submitSolution(body: SubmitRequest): Promise<SubmissionAccepted> {
  const headers = await csrfHeader()
  return request(
    '/submissions',
    {
      method: 'POST',
      body: { ...body, language: LANGUAGE, context: CONTEXT },
      headers,
    },
    isSubmissionAccepted,
  )
}

export interface RunRequest {
  problemId: string
  readVersionId: string
  environmentId: string
  source: string
  input: string
  requestKey: string
}

export async function runSolution(body: RunRequest): Promise<RunAccepted> {
  const headers = await csrfHeader()
  return request(
    '/runs',
    {
      method: 'POST',
      body: { ...body, language: LANGUAGE, context: CONTEXT },
      headers,
    },
    isRunAccepted,
  )
}

export function getRun(id: string, signal?: AbortSignal): Promise<RunResult> {
  return request(`/runs/${encodeURIComponent(id)}`, { signal }, isRunResult)
}
