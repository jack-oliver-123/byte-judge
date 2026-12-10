import type {
  AuthIdentity,
  Difficulty,
  Page,
  PracticeStatus,
  ProblemDetail,
  ProblemNavigation,
  ProblemQuery,
  ProblemSummary,
  RunResult,
  SampleCase,
  Statistics,
  SubmissionDetail,
  SubmissionQuery,
  SubmissionRound,
  SubmissionStatus,
  SubmissionSummary,
  UserProfile,
  Verdict,
} from '@/types/api'

export function isRecord(value: unknown): value is Record<string, unknown> {
  return !!value && typeof value === 'object' && !Array.isArray(value)
}

function isString(value: unknown): value is string {
  return typeof value === 'string'
}

function isNullableString(value: unknown): value is string | null {
  return value === null || value === undefined || isString(value)
}

function isNumber(value: unknown): value is number {
  return typeof value === 'number' && Number.isFinite(value)
}

function isNullableNumber(value: unknown): value is number | null {
  return value === null || value === undefined || isNumber(value)
}

function isArray(value: unknown): value is unknown[] {
  return Array.isArray(value)
}

export function isNull(value: unknown): value is null {
  return value === null
}

const difficulties: string[] = ['EASY', 'MEDIUM', 'HARD']
const practiceStatuses: string[] = ['NOT_TRIED', 'TRIED', 'PASSED']
const verdicts: string[] = ['AC', 'WA', 'CE', 'TLE', 'MLE', 'RE', 'OLE', 'SE']
const submissionStatuses: string[] = ['QUEUED', 'RUNNING', 'FINISHED', 'FAILED']

function isDifficulty(value: unknown): value is Difficulty {
  return typeof value === 'string' && difficulties.includes(value)
}

function isPracticeStatus(value: unknown): value is PracticeStatus {
  return typeof value === 'string' && practiceStatuses.includes(value)
}

function isVerdict(value: unknown): value is Verdict | null {
  return value === null || value === undefined || (isString(value) && verdicts.includes(value))
}

function isSubmissionStatus(value: unknown): value is SubmissionStatus {
  return isString(value) && submissionStatuses.includes(value)
}

function isId(value: unknown): value is string {
  return isString(value) && value.length > 0
}

export function isAuthIdentity(value: unknown): value is AuthIdentity {
  return (
    isRecord(value) &&
    isId(value.userId) &&
    isString(value.account) &&
    (value.role === 'admin' || value.role === 'user')
  )
}

export function isUserProfile(value: unknown): value is UserProfile {
  if (!isRecord(value)) return false
  return (
    isAuthIdentity(value) &&
    isNullableString(value.nickname) &&
    isNullableString(value.bio) &&
    isNullableString(value.phone)
  )
}

function isPage<T>(value: unknown, check: (item: unknown) => item is T): value is Page<T> {
  return (
    isRecord(value) &&
    isArray(value.items) &&
    value.items.every(check) &&
    isNumber(value.total) &&
    isNumber(value.pageNum) &&
    isNumber(value.pageSize)
  )
}

function isProblemSummary(value: unknown): value is ProblemSummary {
  return (
    isRecord(value) &&
    isId(value.id) &&
    isNumber(value.problemNo) &&
    isString(value.title) &&
    (value.difficulty === null || isDifficulty(value.difficulty)) &&
    (value.tags === undefined || value.tags === null || (isArray(value.tags) && value.tags.every(isString))) &&
    (value.practiceStatus === undefined ||
      value.practiceStatus === null ||
      isPracticeStatus(value.practiceStatus))
  )
}

export function isProblemPage(value: unknown): value is Page<ProblemSummary> {
  return isPage(value, isProblemSummary)
}

function isSample(value: unknown): value is SampleCase {
  return isRecord(value) && isString(value.input) && isString(value.output)
}

export function isProblemDetail(value: unknown): value is ProblemDetail {
  return (
    isProblemSummary(value) &&
    isRecord(value) &&
    isString(value.versionId) &&
    isString(value.statement) &&
    isString(value.inputDescription) &&
    isString(value.outputDescription) &&
    (value.samples === undefined || value.samples === null || (isArray(value.samples) && value.samples.every(isSample))) &&
    isNullableNumber(value.timeLimitCpuMs) &&
    isNullableNumber(value.timeLimitWallMs) &&
    isNullableNumber(value.memoryLimitMiB) &&
    isNullableString(value.environmentId) &&
    value.language === 'JAVA_21' &&
    isNullableString(value.compareRule) &&
    isNullableString(value.entryPoint)
  )
}

function isNavItem(value: unknown): boolean {
  return isRecord(value) && isId(value.id) && isNumber(value.problemNo) && isString(value.title)
}

export function isProblemNavigation(value: unknown): value is ProblemNavigation {
  if (!isRecord(value)) return false
  return (
    (value.prev === null || value.prev === undefined || isNavItem(value.prev)) &&
    (value.next === null || value.next === undefined || isNavItem(value.next))
  )
}

function isSubmissionSummary(value: unknown): value is SubmissionSummary {
  return (
    isRecord(value) &&
    isId(value.id) &&
    isId(value.problemId) &&
    isNumber(value.problemNo) &&
    isString(value.problemTitle) &&
    isString(value.language) &&
    isString(value.context) &&
    isNullableString(value.acceptedAt) &&
    isSubmissionStatus(value.status) &&
    isVerdict(value.effectiveVerdict) &&
    isNullableString(value.latestRoundStatus)
  )
}

export function isSubmissionPage(value: unknown): value is Page<SubmissionSummary> {
  return isPage(value, isSubmissionSummary)
}

function isRound(value: unknown): value is SubmissionRound {
  return (
    isRecord(value) &&
    (value.roundId === null || value.roundId === undefined || isId(value.roundId) || isNumber(value.roundId)) &&
    isNumber(value.roundNo) &&
    isString(value.status) &&
    isVerdict(value.verdict) &&
    isNullableString(value.startedAt) &&
    isNullableString(value.finishedAt) &&
    isNullableNumber(value.timeUsedMs) &&
    isNullableNumber(value.memoryUsedKiB) &&
    isNullableString(value.compileMessage) &&
    (value.cases === undefined ||
      (isArray(value.cases) &&
        value.cases.every((item) => isRecord(item) && isNumber(item.caseNo) && isVerdict(item.verdict))))
  )
}

export function isRoundList(value: unknown): value is SubmissionRound[] {
  if (isArray(value)) return value.every(isRound)
  // 兼容 {items:[...]} / {rounds:[...]} 两种包装。
  if (isRecord(value)) {
    const wrapped = value.items ?? value.rounds
    if (isArray(wrapped)) return wrapped.every(isRound)
  }
  return false
}

export function isSubmissionDetail(value: unknown): value is SubmissionDetail {
  if (!isSubmissionSummary(value) || !isRecord(value)) return false
  return (
    isString(value.source) &&
    isNullableString(value.versionId) &&
    isNullableString(value.environmentId) &&
    (value.rounds === undefined || (isArray(value.rounds) && value.rounds.every(isRound)))
  )
}

export function isRunResult(value: unknown): value is RunResult {
  return (
    isRecord(value) &&
    isId(value.id) &&
    isString(value.status) &&
    isVerdict(value.verdict) &&
    isNullableString(value.stdout) &&
    isNullableString(value.stderr) &&
    isNullableString(value.compileDiagnostics) &&
    isNullableNumber(value.timeMs) &&
    isNullableNumber(value.memoryKb) &&
    (value.stdoutTruncated === undefined || typeof value.stdoutTruncated === 'boolean') &&
    (value.stderrTruncated === undefined || typeof value.stderrTruncated === 'boolean') &&
    isNullableString(value.finishedAt)
  )
}

export function isStatistics(value: unknown): value is Statistics {
  return (
    isRecord(value) &&
    isNumber(value.submissionCount) &&
    isNumber(value.acceptedCount) &&
    isNumber(value.solvedProblemCount) &&
    isArray(value.solvedProblems) &&
    value.solvedProblems.every(
      (item) => isRecord(item) && isNumber(item.problemNo) && isString(item.title),
    ) &&
    isNullableString(value.updatedAt)
  )
}

export function isSubmissionAccepted(value: unknown): value is { submissionId: string } {
  return isRecord(value) && isId(value.submissionId)
}

export function isRunAccepted(value: unknown): value is { runId: string } {
  return isRecord(value) && isId(value.runId)
}

export function queryString(query: ProblemQuery | SubmissionQuery): string {
  const params = new URLSearchParams()
  for (const [key, value] of Object.entries(query)) {
    if (value !== undefined && value !== null && value !== '') params.set(key, String(value))
  }
  const result = params.toString()
  return result ? `?${result}` : ''
}
