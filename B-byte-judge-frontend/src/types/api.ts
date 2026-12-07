export interface ApiEnvelope<T> {
  code: number
  data: T
  message: string
  requestId: string
  serverTime: string
}

export interface AuthIdentity {
  userId: string
  account: string
  role: 'admin' | 'user'
}

export interface CsrfToken {
  headerName: string
  token: string
}

export interface ProblemSummary {
  id: string
  problemNo: number
  title: string
  difficulty: 'EASY' | 'MEDIUM' | 'HARD' | null
  status: 'DRAFT' | 'DELETED'
  revision: number
  createdAt: string | null
  updatedAt: string | null
}

export interface ProblemPage {
  items: ProblemSummary[]
  total: number
  pageNum: number
  pageSize: number
}

export interface ArtifactManifest {
  artifactId: string
  kind: string
  caseOrder: number
  displayOrder: number
  fileName: string
  byteSize: number
  contentDigest: string
}

export interface ProblemDetail extends ProblemSummary {
  everPublished: boolean
  draftId: string
  statement: string | null
  inputDescription: string | null
  outputDescription: string | null
  tags: string[] | null
  timeLimitCpuMs: number | null
  timeLimitWallMs: number | null
  memoryLimitMiB: number | null
  artifacts: ArtifactManifest[]
}

export type ValidationRoundStatus = 'RUNNING' | 'PASSED' | 'FAILED' | 'INVALIDATED'
export type ValidationStatus = ValidationRoundStatus | 'UNVERIFIED'
export type ValidationLanguage = 'JAVA_21'
export type ValidationArtifactKind =
  'SAMPLE_INPUT' | 'SAMPLE_OUTPUT' | 'HIDDEN_INPUT' | 'HIDDEN_OUTPUT'
export type ValidationVerdict = 'AC' | 'WA' | 'CE' | 'TLE' | 'MLE' | 'OLE' | 'RE' | 'SE'

export interface ValidationStartRequest {
  language: ValidationLanguage
  environmentId: string
  expectedRevision: number
}

export interface ValidationStatusDetail {
  status: ValidationStatus
  roundId: string | null
  draftRevision: number | null
  contentDigest: string | null
  language: ValidationLanguage | null
  environmentId: string | null
  startedAt: string | null
  finishedAt: string | null
  resultSummary: string | null
  failureReason: string | null
}

export interface ValidationRoundDetail extends ValidationStatusDetail {
  status: ValidationRoundStatus
  roundId: string
  draftRevision: number
  contentDigest: string
  language: ValidationLanguage
  environmentId: string
}

// D4 只声明 POST 返回 roundId、draftRevision、contentDigest 与状态。
export interface ValidationStartResult {
  roundId: string
  draftRevision: number
  contentDigest: string
  status: ValidationRoundStatus
}

export interface ValidationCaseResult {
  caseNo: number
  kind: ValidationArtifactKind
  caseOrder: number
  displayOrder: number
  artifactDigest: string
  verdict: ValidationVerdict | null
  evidenceSummary: string | null
  failureReason: string | null
}
