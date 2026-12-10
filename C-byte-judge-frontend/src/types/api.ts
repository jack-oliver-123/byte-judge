// C 端与 /api/v1 的响应/请求类型。
// 字段以 docs/04 §12.2 与 docs/backend/auth-api.md 已冻结的接口为准；用户侧题目/提交接口
// 由后端并行实现，未冻结字段在这里集中声明，页面只依赖本文件的类型。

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

export type UserProfile = AuthIdentity & {
  nickname: string | null
  bio: string | null
  phone: string | null
}

export type Difficulty = 'EASY' | 'MEDIUM' | 'HARD'
// 个人练习状态：无受理记录为未尝试；存在有效 AC 为已通过；其余有记录为已尝试。
export type PracticeStatus = 'NOT_TRIED' | 'TRIED' | 'PASSED'
export type Verdict = 'AC' | 'WA' | 'CE' | 'TLE' | 'MLE' | 'RE' | 'OLE' | 'SE'
export type SubmissionStatus = 'QUEUED' | 'RUNNING' | 'FINISHED' | 'FAILED'
export type Language = 'JAVA_21'

export interface Page<T> {
  items: T[]
  total: number
  pageNum: number
  pageSize: number
}

export interface ProblemSummary {
  id: string
  problemNo: number
  title: string
  difficulty: Difficulty | null
  tags: string[] | null
  // 游客不返回该字段；个人状态由服务端按当前用户汇总。
  practiceStatus?: PracticeStatus | null
}

export interface SampleCase {
  caseOrder: number | null
  input: string
  output: string
}

export interface ProblemDetail extends ProblemSummary {
  // 阅读版本标识（雪花 long 按十进制字符串传输），提交/运行时作为 readVersionId 回传。
  versionId: string
  statement: string
  inputDescription: string
  outputDescription: string
  samples: SampleCase[] | null
  timeLimitCpuMs: number | null
  timeLimitWallMs: number | null
  memoryLimitMiB: number | null
  environmentId: string | null
  language: Language
  compareRule: string | null
  entryPoint: string | null
}

export interface ProblemNavItem {
  id: string
  problemNo: number
  title: string
}

export interface ProblemNavigation {
  prev: ProblemNavItem | null
  next: ProblemNavItem | null
}

export interface SubmissionAccepted {
  submissionId: string
}

export interface RunAccepted {
  runId: string
}

export interface SubmissionSummary {
  id: string
  problemId: string
  problemNo: number
  problemTitle: string
  language: Language
  context: 'PRACTICE'
  acceptedAt: string | null
  // 生命周期取自当前活动轮次；没有活动轮次时为 FINISHED。
  status: SubmissionStatus
  effectiveVerdict: Verdict | null
  latestRoundStatus: string | null
}

export interface SubmissionRound {
  roundId: string | number | null
  roundNo: number
  status: string
  verdict: Verdict | null
  startedAt: string | null
  finishedAt: string | null
  timeUsedMs: number | null
  memoryUsedKiB: number | null
  compileMessage: string | null
  cases: { caseNo: number; verdict: Verdict | null }[]
}

export interface SubmissionDetail extends SubmissionSummary {
  source: string
  versionId: string | null
  environmentId: string | null
  rounds: SubmissionRound[]
}

export interface RunResult {
  id: string
  status: string
  verdict: Verdict | null
  stdout: string | null
  stderr: string | null
  compileDiagnostics: string | null
  timeMs: number | null
  memoryKb: number | null
  stdoutTruncated: boolean
  stderrTruncated: boolean
  finishedAt: string | null
}

export interface Statistics {
  submissionCount: number
  acceptedCount: number
  solvedProblemCount: number
  solvedProblems: { problemNo: number; title: string }[]
  updatedAt: string | null
}

export interface ProblemQuery {
  keyword?: string
  difficulty?: Difficulty | ''
  tag?: string
  status?: PracticeStatus | ''
  pageNum: number
  pageSize: number
}

export interface SubmissionQuery {
  problemId?: string
  verdict?: Verdict | ''
  status?: SubmissionStatus | ''
  pageNum: number
  pageSize: number
}
