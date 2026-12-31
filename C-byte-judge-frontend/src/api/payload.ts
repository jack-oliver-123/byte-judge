import type {
  AuthIdentity,
  Difficulty,
  Page,
  ProblemDetail,
  MessageItem,
  MessagePage,
  MessageQuery,
  ProblemNavigation,
  ProblemQuery,
  ProblemSummary,
  RunAccepted,
  RunResult,
  SampleCase,
  Statistics,
  SubmissionAccepted,
  SubmissionDetail,
  SubmissionQuery,
  SubmissionRound,
  SubmissionStatus,
  SubmissionSummary,
  UnreadCount,
  UserProfile,
  ContestProblemResult,
  ContestProblemView,
  ContestQuery,
  ContestSummary,
  MyContestItem,
  StandingEntry,
  StandingsView,
  Verdict,
  RunVerdict,
  PracticeStatus,
  HistoricalProblem,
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
const verdicts: string[] = ['AC', 'WA', 'CE', 'TLE', 'MLE', 'RE', 'OLE', 'SE']
const runVerdicts: string[] = [
  'RUN_COMPLETED',
  'COMPILE_ERROR',
  'RUNTIME_ERROR',
  'RESOURCE_LIMIT',
  'SYSTEM_ERROR',
]
const submissionStatuses: string[] = ['WAITING', 'RUNNING', 'FINISHED']
const scenarios: string[] = ['PRACTICE', 'CONTEST', 'POST_CONTEST']
const practiceStatuses: string[] = ['UNTRIED', 'ATTEMPTED', 'PASSED']

function isDifficulty(value: unknown): value is Difficulty {
  return typeof value === 'string' && difficulties.includes(value)
}

function isVerdict(value: unknown): value is Verdict | null {
  return value === null || value === undefined || (isString(value) && verdicts.includes(value))
}

/** RUN verdicts are distinct from submission verdicts; AC/WA are invalid here. */
function isRunVerdict(value: unknown): value is RunVerdict | null {
  return value === null || value === undefined || (isString(value) && runVerdicts.includes(value))
}

function isSubmissionStatus(value: unknown): value is SubmissionStatus {
  return isString(value) && submissionStatuses.includes(value)
}

/** Public problem/identity ids are decimal strings (String.valueOf in backend). */
function isId(value: unknown): value is string {
  return isString(value) && /^\d+$/.test(value)
}

/** Every Java long id in JSON responses is a decimal string, preserving 64-bit precision. */
function isNullableId(value: unknown): value is string | null {
  return value === null || isId(value)
}

export function isPracticeStatus(value: unknown): value is PracticeStatus {
  return isString(value) && practiceStatuses.includes(value)
}

function isNullablePracticeStatus(value: unknown): value is PracticeStatus | null {
  return value === null || isPracticeStatus(value)
}

export function isAuthIdentity(value: unknown): value is AuthIdentity {
  return (
    isRecord(value) &&
    isId(value.userId) &&
    isString(value.account) &&
    (value.role === 'admin' || value.role === 'user')
  )
}

/** GET /users/me/profile returns exactly {nickname,bio,phone}; all fields must be present. */
export function isUserProfile(value: unknown): value is UserProfile {
  return (
    isRecord(value) &&
    Object.hasOwn(value, 'nickname') &&
    Object.hasOwn(value, 'bio') &&
    Object.hasOwn(value, 'phone') &&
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

/** PublicProblemService.Summary: decimal-string ids and owner-only practiceStatus. */
function isProblemSummary(value: unknown, personal: boolean): value is ProblemSummary {
  return (
    isRecord(value) &&
    isId(value.id) &&
    isId(value.versionId) &&
    isNumber(value.problemNo) &&
    isNumber(value.versionNo) &&
    isString(value.title) &&
    (value.difficulty === null || isDifficulty(value.difficulty)) &&
    (value.tags === null ||
      value.tags === undefined ||
      (isArray(value.tags) && value.tags.every(isString))) &&
    (personal
      ? Object.hasOwn(value, 'practiceStatus') && isNullablePracticeStatus(value.practiceStatus)
      : !Object.hasOwn(value, 'practiceStatus'))
  )
}

export function isProblemPage(value: unknown, personal = false): value is Page<ProblemSummary> {
  return isPage(value, (item) => isProblemSummary(item, personal))
}

export function isHistoricalProblem(value: unknown): value is HistoricalProblem {
  return (
    isRecord(value) &&
    isId(value.versionId) &&
    isNumber(value.versionNo) &&
    isString(value.title) &&
    (value.difficulty === null || isDifficulty(value.difficulty)) &&
    (value.tags === null ||
      value.tags === undefined ||
      (isArray(value.tags) && value.tags.every(isString))) &&
    isString(value.statement) &&
    isString(value.inputDescription) &&
    isString(value.outputDescription) &&
    isNullableNumber(value.timeLimitCpuMs) &&
    isNullableNumber(value.timeLimitWallMs) &&
    isNullableNumber(value.memoryLimitMiB) &&
    value.language === 'JAVA_21' &&
    (value.samples === null ||
      value.samples === undefined ||
      (isArray(value.samples) && value.samples.every(isSample)))
  )
}

/** PublicProblemService.Sample: kind SAMPLE_INPUT/SAMPLE_OUTPUT, caseOrder, content. */
function isSample(value: unknown): value is SampleCase {
  return (
    isRecord(value) &&
    (value.kind === 'SAMPLE_INPUT' || value.kind === 'SAMPLE_OUTPUT') &&
    isNumber(value.caseOrder) &&
    isString(value.content)
  )
}

export function isProblemDetail(value: unknown, personal = false): value is ProblemDetail {
  return (
    isProblemSummary(value, personal) &&
    isRecord(value) &&
    isString(value.statement) &&
    isString(value.inputDescription) &&
    isString(value.outputDescription) &&
    isNullableNumber(value.timeLimitCpuMs) &&
    isNullableNumber(value.timeLimitWallMs) &&
    isNullableNumber(value.memoryLimitMiB) &&
    value.language === 'JAVA_21' &&
    (value.samples === null ||
      value.samples === undefined ||
      (isArray(value.samples) && value.samples.every(isSample)))
  )
}

/** PublicProblemService.Navigation uses previous/next. */
export function isProblemNavigation(value: unknown): value is ProblemNavigation {
  if (!isRecord(value)) return false
  if (!Object.hasOwn(value, 'previous') || !Object.hasOwn(value, 'next')) return false
  return (
    (value.previous === null || isProblemSummary(value.previous, false)) &&
    (value.next === null || isProblemSummary(value.next, false))
  )
}

/** SubmissionRepository.SubmissionRecord public projection. */
function isSubmissionSummary(value: unknown): value is SubmissionSummary {
  return (
    isRecord(value) &&
    isId(value.id) &&
    isId(value.problemId) &&
    isId(value.readVersionId) &&
    isString(value.environmentId) &&
    value.language === 'JAVA_21' &&
    isString(value.sourceCode) &&
    isString(value.scenario) &&
    scenarios.includes(value.scenario) &&
    isSubmissionStatus(value.status) &&
    isVerdict(value.effectiveVerdict) &&
    isNullableId(value.contestId) &&
    isNullableId(value.verifiedVersionId) &&
    isString(value.createdAt)
  )
}

export function isSubmissionPage(value: unknown): value is Page<SubmissionSummary> {
  return isPage(value, isSubmissionSummary)
}

/** SubmissionRepository.RoundRecord: id, submissionId, roundNo, status, verdict, diagnostics. */
function isRound(value: unknown): value is SubmissionRound {
  return (
    isRecord(value) &&
    isId(value.id) &&
    isId(value.submissionId) &&
    isNumber(value.roundNo) &&
    isString(value.status) &&
    isVerdict(value.verdict) &&
    isNullableString(value.diagnostics)
  )
}

export function isRoundList(value: unknown): value is SubmissionRound[] {
  return isArray(value) && value.every(isRound)
}

export function isSubmissionDetail(value: unknown): value is SubmissionDetail {
  return (
    isSubmissionSummary(value) &&
    isRecord(value) &&
    isArray(value.rounds) &&
    value.rounds.every(isRound)
  )
}

/** GET /submissions/{id} omits rounds; /rounds is a separate endpoint. */
export function isSubmissionRecord(value: unknown): value is SubmissionSummary {
  return isSubmissionSummary(value)
}

/** RunRepository.RunRecord. */
export function isRunResult(value: unknown): value is RunResult {
  return (
    isRecord(value) &&
    isId(value.id) &&
    isId(value.problemId) &&
    isString(value.sourceCode) &&
    isString(value.customInput) &&
    (value.status === 'WAITING' || value.status === 'RUNNING' || value.status === 'FINISHED') &&
    isRunVerdict(value.verdict) &&
    isNullableString(value.stdout) &&
    isNullableString(value.stderr) &&
    typeof value.stdoutTruncated === 'boolean' &&
    typeof value.stderrTruncated === 'boolean' &&
    isString(value.createdAt)
  )
}

/** SubmissionService.Statistics: submissions, accepted, passedProblems, passedProblemIds. */
export function isStatistics(value: unknown): value is Statistics {
  return (
    isRecord(value) &&
    isNumber(value.submissions) &&
    isNumber(value.accepted) &&
    isNumber(value.passedProblems) &&
    isArray(value.passedProblemIds) &&
    value.passedProblemIds.every(isId)
  )
}

export function isSubmissionAccepted(value: unknown): value is SubmissionAccepted {
  return isRecord(value) && isId(value.submissionId)
}

export function isRunAccepted(value: unknown): value is RunAccepted {
  return isRecord(value) && isId(value.runId)
}

const messageEvents: string[] = ['REGISTERED', 'RESCHEDULED', 'CANCELLED', 'SETTLED', 'REJUDGED']

export function isMessageItem(value: unknown): value is MessageItem {
  return (
    isRecord(value) &&
    isId(value.id) &&
    isId(value.contestId) &&
    isString(value.eventType) &&
    messageEvents.includes(value.eventType) &&
    isString(value.title) &&
    isString(value.summary) &&
    isString(value.createdAt) &&
    isNullableString(value.readAt) &&
    isNullableString(value.targetPath)
  )
}

export function isMessagePage(value: unknown): value is MessagePage {
  return (
    isRecord(value) &&
    isArray(value.items) &&
    value.items.every(isMessageItem) &&
    isNumber(value.total) &&
    isNumber(value.pageNum) &&
    isNumber(value.pageSize)
  )
}

export function isUnreadCount(value: unknown): value is UnreadCount {
  return isRecord(value) && isNumber(value.unreadCount)
}

const contestTimeStatuses: string[] = ['UPCOMING', 'RUNNING', 'ENDED']
const contestSettlementStatuses: string[] = ['UNSETTLED', 'SETTLING', 'SETTLED', 'CORRECTING']
const contestPublishStatuses: string[] = ['DRAFT', 'PUBLISHED', 'WITHDRAWN', 'DELETED']

function isNullableNumberValue(value: unknown): value is number | null {
  return value === null || value === undefined || isNumber(value)
}

export function isContestSummary(value: unknown): value is ContestSummary {
  return (
    isRecord(value) &&
    isId(value.contestId) &&
    isString(value.name) &&
    isString(value.description) &&
    isString(value.startAt) &&
    isString(value.endAt) &&
    isString(value.timeStatus) &&
    contestTimeStatuses.includes(value.timeStatus) &&
    isString(value.publishStatus) &&
    contestPublishStatuses.includes(value.publishStatus) &&
    isString(value.settlementStatus) &&
    contestSettlementStatuses.includes(value.settlementStatus) &&
    isNumber(value.registrationCount) &&
    typeof value.registered === 'boolean' &&
    isString(value.actionLabel) &&
    isNullableNumberValue(value.problemCount)
  )
}

export function isContestPage(value: unknown): value is Page<ContestSummary> {
  return (
    isRecord(value) &&
    isArray(value.items) &&
    value.items.every(isContestSummary) &&
    isNumber(value.total) &&
    isNumber(value.pageNum) &&
    isNumber(value.pageSize)
  )
}

export function isMyContestItem(value: unknown): value is MyContestItem {
  return (
    isRecord(value) &&
    isContestSummary(value.contest) &&
    isNullableString(value.participation) &&
    (value.rank === null || value.rank === undefined || isNumber(value.rank)) &&
    isNullableString(value.cancellationNotice)
  )
}

export function isMyContestPage(value: unknown): value is Page<MyContestItem> {
  return (
    isRecord(value) &&
    isArray(value.items) &&
    value.items.every(isMyContestItem) &&
    isNumber(value.total) &&
    isNumber(value.pageNum) &&
    isNumber(value.pageSize)
  )
}

export function isContestProblemView(value: unknown): value is ContestProblemView {
  return (
    isRecord(value) &&
    isId(value.contestId) &&
    isNumber(value.position) &&
    isId(value.problemId) &&
    isId(value.versionId) &&
    isNumber(value.problemNo) &&
    isNumber(value.versionNo) &&
    isString(value.title) &&
    (value.difficulty === null ||
      value.difficulty === undefined ||
      isDifficulty(value.difficulty)) &&
    (value.tags === null ||
      value.tags === undefined ||
      (isArray(value.tags) && value.tags.every(isString))) &&
    isString(value.statement) &&
    isString(value.inputDescription) &&
    isString(value.outputDescription) &&
    isNullableNumber(value.timeLimitCpuMs) &&
    isNullableNumber(value.timeLimitWallMs) &&
    isNullableNumber(value.memoryLimitMiB) &&
    value.language === 'JAVA_21' &&
    !Object.hasOwn(value, 'materialJson') &&
    !Object.hasOwn(value, 'contentDigest') &&
    (value.samples === null ||
      value.samples === undefined ||
      (isArray(value.samples) && value.samples.every(isSampleCase)))
  )
}

function isSampleCase(value: unknown): value is SampleCase {
  return (
    isRecord(value) &&
    (value.kind === 'SAMPLE_INPUT' || value.kind === 'SAMPLE_OUTPUT') &&
    isNumber(value.caseOrder) &&
    isString(value.content)
  )
}

function isContestProblemResult(value: unknown): value is ContestProblemResult {
  return (
    isRecord(value) &&
    isNumber(value.position) &&
    (value.status === 'SOLVED' || value.status === 'FAILED' || value.status === 'UNSOLVED') &&
    isNumber(value.penaltyMinutes) &&
    isNullableString(value.firstAcceptedAt)
  )
}

function isStandingEntry(value: unknown): value is StandingEntry {
  return (
    isRecord(value) &&
    isNumber(value.rank) &&
    isId(value.userId) &&
    isNullableString(value.nickname) &&
    isNumber(value.solved) &&
    isNumber(value.penalty) &&
    isNumber(value.lastAcMs) &&
    isArray(value.problems) &&
    !Object.hasOwn(value, 'sourceCode') &&
    !Object.hasOwn(value, 'phone') &&
    value.problems.every(isContestProblemResult)
  )
}

export function isStandingsView(value: unknown): value is StandingsView {
  return (
    isRecord(value) &&
    isId(value.contestId) &&
    isString(value.timeStatus) &&
    contestTimeStatuses.includes(value.timeStatus) &&
    isString(value.settlementStatus) &&
    contestSettlementStatuses.includes(value.settlementStatus) &&
    isNumber(value.rankRevision) &&
    isNullableString(value.settledAt) &&
    isArray(value.entries) &&
    value.entries.every(isStandingEntry)
  )
}

export function queryString(
  query: ProblemQuery | SubmissionQuery | MessageQuery | ContestQuery,
): string {
  const params = new URLSearchParams()
  for (const [key, value] of Object.entries(query)) {
    if (value !== undefined && value !== null && value !== '') params.set(key, String(value))
  }
  const result = params.toString()
  return result ? `?${result}` : ''
}
