// C 端与 /api/v1 的响应/请求类型。
// 字段以 backend legion/charlie 的实际控制器与记录为准
// （docs/backend/c-side-user-loop-api.md、SelfProfileController、PublicProblemService、
//  SubmissionService、SubmissionRepository、RunRepository）。页面只依赖本文件的类型。

export interface ApiEnvelope<T> {
  code: number
  data: T
  message: string
  requestId: string
  serverTime: string
}

export interface CsrfToken {
  headerName: string
  token: string
}

export interface AuthIdentity {
  userId: string
  account: string
  role: 'admin' | 'user'
}

/** GET/POST /users/me/profile — only these three fields exist. */
export interface UserProfile {
  nickname: string | null
  bio: string | null
  phone: string | null
}

export type Difficulty = 'EASY' | 'MEDIUM' | 'HARD'
export type Verdict = 'AC' | 'WA' | 'CE' | 'TLE' | 'MLE' | 'RE' | 'OLE' | 'SE'
/** RUN verdicts from HttpJudgeRunClient — never AC/WA (RUN does not compare answers). */
export type RunVerdict =
  'RUN_COMPLETED' | 'COMPILE_ERROR' | 'RUNTIME_ERROR' | 'RESOURCE_LIMIT' | 'SYSTEM_ERROR'
/** Submission / RUN lifecycle constraint in V1__create_submission.sql. */
export type SubmissionStatus = 'WAITING' | 'RUNNING' | 'FINISHED'
export type Language = 'JAVA_21'

export interface Page<T> {
  items: T[]
  total: number
  pageNum: number
  pageSize: number
}

export type PracticeStatus = 'UNTRIED' | 'ATTEMPTED' | 'PASSED'

/** PublicProblemService.Summary: ids are decimal strings; practiceStatus only for the owner. */
export interface ProblemSummary {
  id: string
  versionId: string
  problemNo: number
  versionNo: number
  title: string
  difficulty: Difficulty | null
  tags: string[] | null
  practiceStatus?: PracticeStatus | null
}

export interface HistoricalProblem {
  versionId: string
  versionNo: number
  title: string
  difficulty: Difficulty | null
  tags: string[] | null
  statement: string
  inputDescription: string
  outputDescription: string
  timeLimitCpuMs: number | null
  timeLimitWallMs: number | null
  memoryLimitMiB: number | null
  language: Language
  samples: SampleCase[] | null
}

/** PublicProblemService.Sample — kind is SAMPLE_INPUT or SAMPLE_OUTPUT. */
export interface SampleCase {
  kind: 'SAMPLE_INPUT' | 'SAMPLE_OUTPUT'
  caseOrder: number
  content: string
}

/** PublicProblemService.PublicProblem — no environmentId/compareRule/entryPoint in public view. */
export interface ProblemDetail extends ProblemSummary {
  statement: string
  inputDescription: string
  outputDescription: string
  timeLimitCpuMs: number | null
  timeLimitWallMs: number | null
  memoryLimitMiB: number | null
  language: Language
  samples: SampleCase[] | null
}

/** PublicProblemService.Navigation uses previous/next (not prev/next). */
export interface ProblemNavigation {
  previous: ProblemSummary | null
  next: ProblemSummary | null
}

export interface SubmissionAccepted {
  submissionId: string
}

export interface RunAccepted {
  runId: string
}

/** SubmissionRepository.SubmissionRecord (public projection). */
export interface SubmissionSummary {
  id: string
  problemId: string
  readVersionId: string
  environmentId: string
  language: Language
  sourceCode: string
  scenario: 'PRACTICE' | 'CONTEST' | 'POST_CONTEST'
  status: SubmissionStatus
  effectiveVerdict: Verdict | null
  contestId: string | null
  verifiedVersionId: string | null
  createdAt: string
}

/** SubmissionRepository.RoundRecord. */
export interface SubmissionRound {
  id: string
  submissionId: string
  roundNo: number
  status: string
  verdict: Verdict | null
  diagnostics: string | null
}

export interface SubmissionDetail extends SubmissionSummary {
  rounds: SubmissionRound[]
}

/** RunRepository.RunRecord. */
export interface RunResult {
  id: string
  problemId: string
  sourceCode: string
  customInput: string
  status: 'WAITING' | 'RUNNING' | 'FINISHED'
  verdict: RunVerdict | null
  stdout: string | null
  stderr: string | null
  stdoutTruncated: boolean
  stderrTruncated: boolean
  createdAt: string
}

/** SubmissionService.Statistics — counts and problem IDs only, no titles/timestamps. */
export interface Statistics {
  submissions: number
  accepted: number
  passedProblems: number
  passedProblemIds: string[]
}

export type MessageStatus = 'READ' | 'UNREAD'
export type ContestMessageEvent =
  'REGISTERED' | 'RESCHEDULED' | 'CANCELLED' | 'SETTLED' | 'REJUDGED'

export interface MessageItem {
  id: string
  contestId: string
  eventType: ContestMessageEvent
  title: string
  summary: string
  createdAt: string
  readAt: string | null
  targetPath: string | null
}

export interface MessageQuery {
  status?: MessageStatus | ''
  pageNum: number
  pageSize: number
}

export type MessagePage = Page<MessageItem>

export interface UnreadCount {
  unreadCount: number
}

export interface ProblemQuery {
  keyword?: string
  difficulty?: Difficulty | ''
  tags?: string
  practiceStatus?: PracticeStatus | ''
  pageNum: number
  pageSize: number
}

export interface SubmissionQuery {
  problemId?: string
  verdict?: Verdict | ''
  language?: Language | ''
  status?: SubmissionStatus | ''
  scenario?: 'PRACTICE' | 'CONTEST' | 'POST_CONTEST' | ''
  contestId?: string
  from?: string
  to?: string
  pageNum: number
  pageSize: number
}

export type ContestTimeStatus = 'UPCOMING' | 'RUNNING' | 'ENDED'
export type ContestSettlementStatus = 'UNSETTLED' | 'SETTLING' | 'SETTLED' | 'CORRECTING'
export type ContestCategory = 'ALL' | 'RECOMMENDED' | 'HISTORY'

export interface ContestSummary {
  contestId: string
  name: string
  description: string
  startAt: string
  endAt: string
  timeStatus: ContestTimeStatus
  publishStatus: 'DRAFT' | 'PUBLISHED' | 'WITHDRAWN' | 'DELETED'
  settlementStatus: ContestSettlementStatus
  registrationCount: number
  registered: boolean
  actionLabel: string
  problemCount: number | null
}

export interface MyContestItem {
  contest: ContestSummary
  participation: string | null
  rank: number | null
  cancellationNotice: string | null
}

export interface ContestProblemView {
  contestId: string
  position: number
  problemId: string
  versionId: string
  problemNo: number
  versionNo: number
  title: string
  difficulty: Difficulty | null
  tags: string[] | null
  statement: string
  inputDescription: string
  outputDescription: string
  timeLimitCpuMs: number | null
  timeLimitWallMs: number | null
  memoryLimitMiB: number | null
  language: Language
  samples: SampleCase[] | null
}

export interface ContestProblemResult {
  position: number
  status: 'SOLVED' | 'FAILED' | 'UNSOLVED'
  penaltyMinutes: number
  firstAcceptedAt: string | null
}

export interface StandingEntry {
  rank: number
  userId: string
  nickname: string | null
  solved: number
  penalty: number
  lastAcMs: number
  problems: ContestProblemResult[]
}

export interface StandingsView {
  contestId: string
  timeStatus: ContestTimeStatus
  settlementStatus: ContestSettlementStatus
  rankRevision: number
  settledAt: string | null
  entries: StandingEntry[]
}

export interface ContestQuery {
  keyword?: string
  from?: string
  to?: string
  status?: ContestTimeStatus | ''
  category?: ContestCategory
  pageNum: number
  pageSize: number
}

export interface ContestSubmitRequest {
  position: number
  problemId: string
  versionId: string
  language: Language
  environmentId: string
  sourceCode: string
  requestKey: string
  scenario: 'CONTEST' | 'POST_CONTEST'
}

export interface ContestRunRequest {
  position: number
  sourceCode: string
  customInput: string
  requestKey: string
}
