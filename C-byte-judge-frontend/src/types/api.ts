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

/** Java long IDs in submission/run/statistics records are serialized as JSON numbers;
 *  accept both numbers and decimal strings and normalize at call sites. */
export type NumericId = string | number

export interface Page<T> {
  items: T[]
  total: number
  pageNum: number
  pageSize: number
}

/** PublicProblemService.Summary */
export interface ProblemSummary {
  id: string
  problemNo: number
  versionNo: number
  title: string
  difficulty: Difficulty | null
  tags: string[] | null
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
  submissionId: NumericId
}

export interface RunAccepted {
  runId: NumericId
}

/** SubmissionRepository.SubmissionRecord (public projection). */
export interface SubmissionSummary {
  id: NumericId
  problemId: NumericId
  readVersionId: NumericId
  environmentId: string
  language: Language
  sourceCode: string
  scenario: string
  status: SubmissionStatus
  effectiveVerdict: Verdict | null
  createdAt: string
}

/** SubmissionRepository.RoundRecord. */
export interface SubmissionRound {
  id: NumericId
  submissionId: NumericId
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
  id: NumericId
  problemId: NumericId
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
  passedProblemIds: NumericId[]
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
  pageNum: number
  pageSize: number
}

export interface SubmissionQuery {
  problemId?: string
  verdict?: Verdict | ''
  pageNum: number
  pageSize: number
}
