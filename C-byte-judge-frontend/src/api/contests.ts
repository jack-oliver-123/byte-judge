import { csrfHeader, request } from '@/api/http'
import {
  isContestPage,
  isContestProblemView,
  isContestSummary,
  isMyContestPage,
  isStandingsView,
  queryString,
} from '@/api/payload'
import type {
  ContestProblemView,
  ContestQuery,
  ContestRunRequest,
  ContestSubmitRequest,
  ContestSummary,
  MyContestItem,
  Page,
  StandingsView,
} from '@/types/api'

export interface MyContestQuery {
  status?: 'UPCOMING' | 'RUNNING' | 'ENDED' | ''
  from?: string
  to?: string
  pageNum: number
  pageSize: number
}

export function getContests(
  query: ContestQuery,
  signal?: AbortSignal,
): Promise<Page<ContestSummary>> {
  return request(`/contests${queryString(query)}`, { signal }, isContestPage)
}

export function getContest(id: string, signal?: AbortSignal): Promise<ContestSummary> {
  return request(`/contests/${encodeURIComponent(id)}`, { signal }, isContestSummary)
}

export async function registerContest(
  id: string,
): Promise<{ contestId: string; registered: string }> {
  const headers = await csrfHeader()
  return request(
    `/contests/${encodeURIComponent(id)}/register`,
    { method: 'POST', headers },
    (value): value is { contestId: string; registered: string } =>
      !!value &&
      typeof value === 'object' &&
      typeof (value as { contestId?: unknown }).contestId === 'string' &&
      (value as { registered?: unknown }).registered === 'true',
  )
}

export function getMyContests(
  query: MyContestQuery,
  signal?: AbortSignal,
): Promise<Page<MyContestItem>> {
  return request(`/me/contests${queryString(query)}`, { signal }, isMyContestPage)
}

export function getContestProblems(
  id: string,
  signal?: AbortSignal,
): Promise<ContestProblemView[]> {
  return request(
    `/contests/${encodeURIComponent(id)}/problems`,
    { signal },
    (value) => Array.isArray(value) && value.every(isContestProblemView),
  )
}

export function getContestStandings(id: string, signal?: AbortSignal): Promise<StandingsView> {
  return request(`/contests/${encodeURIComponent(id)}/standings`, { signal }, isStandingsView)
}

export async function submitContestSolution(
  id: string,
  body: ContestSubmitRequest,
): Promise<{ submissionId: string }> {
  const headers = await csrfHeader()
  return request(
    `/contests/${encodeURIComponent(id)}/submissions`,
    { method: 'POST', body, headers },
    (value): value is { submissionId: string } =>
      !!value &&
      typeof value === 'object' &&
      typeof (value as { submissionId?: unknown }).submissionId === 'string',
  )
}

export async function runContestSolution(
  id: string,
  body: ContestRunRequest,
): Promise<{ runId: string }> {
  const headers = await csrfHeader()
  return request(
    `/contests/${encodeURIComponent(id)}/runs`,
    { method: 'POST', body, headers },
    (value): value is { runId: string } =>
      !!value &&
      typeof value === 'object' &&
      typeof (value as { runId?: unknown }).runId === 'string',
  )
}
