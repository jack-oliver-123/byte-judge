import { csrfHeader, request } from '@/api/http'
import {
  isRunAccepted,
  isRunResult,
  isRoundList,
  isStatistics,
  isSubmissionAccepted,
  isSubmissionRecord,
  isSubmissionPage,
  queryString,
} from '@/api/payload'
import type {
  Page,
  RunAccepted,
  RunResult,
  Statistics,
  SubmissionAccepted,
  SubmissionQuery,
  SubmissionRound,
  SubmissionSummary,
} from '@/types/api'

export function getSubmissions(
  query: SubmissionQuery,
  signal?: AbortSignal,
): Promise<Page<SubmissionSummary>> {
  return request(`/submissions${queryString(query)}`, { signal }, isSubmissionPage)
}

/** GET /submissions/{id} returns a SubmissionRecord without rounds. */
export function getSubmission(id: string, signal?: AbortSignal): Promise<SubmissionSummary> {
  return request(`/submissions/${encodeURIComponent(id)}`, { signal }, isSubmissionRecord)
}

export function getSubmissionRounds(
  id: string,
  signal?: AbortSignal,
): Promise<SubmissionRound[]> {
  return request(`/submissions/${encodeURIComponent(id)}/rounds`, { signal }, isRoundList)
}

export function getStatistics(signal?: AbortSignal): Promise<Statistics> {
  return request('/me/statistics', { signal }, isStatistics)
}

/** Strict backend DTO: exactly 7 fields, no context/userId. */
export interface SubmitRequest {
  problemId: string
  readVersionId: string
  language: 'JAVA_21'
  environmentId: string
  sourceCode: string
  requestKey: string
  scenario: string
}

export async function submitSolution(body: SubmitRequest): Promise<SubmissionAccepted> {
  const headers = await csrfHeader()
  return request('/submissions', { method: 'POST', body, headers }, isSubmissionAccepted)
}

/** Strict backend DTO: exactly 4 fields, no readVersionId/environmentId/context. */
export interface RunRequest {
  problemId: string
  sourceCode: string
  customInput: string
  requestKey: string
}

export async function runSolution(body: RunRequest): Promise<RunAccepted> {
  const headers = await csrfHeader()
  return request('/runs', { method: 'POST', body, headers }, isRunAccepted)
}

export function getRun(id: string, signal?: AbortSignal): Promise<RunResult> {
  return request(`/runs/${encodeURIComponent(id)}`, { signal }, isRunResult)
}
