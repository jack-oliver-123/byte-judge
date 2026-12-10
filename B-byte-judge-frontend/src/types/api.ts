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
  nickname?: string | null
  bio?: string | null
  phoneMasked?: string | null
}

export interface CsrfToken {
  headerName: string
  token: string
}

export type UserStatus = 'NORMAL' | 'DISABLED'

export interface AdminUserItem {
  id: string
  account: string
  nickname: string | null
  phoneMasked: string | null
  status: UserStatus
  createdAt: string | null
  updatedAt: string | null
}

export interface UserPage {
  items: AdminUserItem[]
  total: number
  pageNum: number
  pageSize: number
}

export interface PhoneRevealResult {
  id: string
  phone: string | null
}

export interface UserStatusReceipt {
  id: string
  status: UserStatus
}

// PUBLISHED 表示该题正在服务某个不可变版本；下架后回到 DRAFT，因此只有 DRAFT 可编辑、可删除。
export type ProblemStatus = 'DRAFT' | 'PUBLISHED' | 'DELETED'

export interface ProblemSummary {
  id: string
  problemNo: number
  title: string
  difficulty: 'EASY' | 'MEDIUM' | 'HARD' | null
  status: ProblemStatus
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

export interface ArtifactChangeReceipt extends ArtifactManifest {
  revision: number
}

export interface ArtifactDeletionReceipt {
  artifactId: string
  revision: number
}

export interface ArtifactReorderReceipt {
  artifacts: ArtifactManifest[]
  revision: number
}

export interface ArtifactOrderItem {
  artifactId: string
  displayOrder: number
}

// 校验程序元数据：按语言寻址，没有标识符、没有路径、没有正文。
export interface DraftProgramView {
  language: ValidationLanguage
  contentDigest: string
  byteSize: number
  fileName: string
  updatedAt: string | null
}

// 上传/替换/删除程序的回执：不带更新时间，但带一个草稿修订号，供下一次写入使用。
export interface ProgramReceipt extends Omit<DraftProgramView, 'updatedAt'> {
  revision: number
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
  programs: DraftProgramView[]
}

// 发布与下架（规格 006）。版本标识与轮次标识都是雪花 long，按十进制字符串传输。
export type PublicationVersionStatus = 'PUBLISHED' | 'WITHDRAWN'

export interface PublicationVersion {
  versionId: string
  versionNo: number
  draftRevision: number
  contentDigest: string
  language: ValidationLanguage
  environmentId: string
  validationRoundId: string
  status: PublicationVersionStatus
  publishedAt: string | null
  withdrawnAt: string | null
}

// problemStatus 取存储的题目状态：PUBLISHED 表示在服，下架后回到 DRAFT。
// version 为 null 表示当前没有在服版本（从未发布或已下架）。
export interface PublicationView {
  id: string
  problemNo: number
  problemStatus: 'DRAFT' | 'PUBLISHED'
  version: PublicationVersion | null
  repeated: boolean
}

export type PublicationGateReason =
  | 'REVISION_CHANGED'
  | 'ENVIRONMENT_MISMATCH'
  | 'CONTENT_CHANGED'
  | 'VALIDATION_NOT_PASSED'
  | 'ALREADY_PUBLISHED'

// 409 / 40910 的 data：闸门拒绝的具体子句与服务器当前修订。
export interface PublicationConflict {
  reason: PublicationGateReason
  currentRevision: number
  currentContentDigest: string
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

// 后端 roundId 为 Long，经 JSON 序列化为 number；历史数据也可能以字符串返回。
export type ValidationRoundId = string | number

export interface ValidationStatusDetail {
  status: ValidationStatus
  roundId: ValidationRoundId | null
  problemId?: number
  roundNo?: number | null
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
  roundId: ValidationRoundId
  draftRevision: number
  contentDigest: string
  language: ValidationLanguage
  environmentId: string
}

// 后端 POST 返回完整 latest 视图，而不只是 D4 声明的四个字段。
export type ValidationStartResult = ValidationStatusDetail & {
  status: ValidationRoundStatus
  roundId: ValidationRoundId
  draftRevision: number
  contentDigest: string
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

export interface ValidationCaseListView {
  cases: ValidationCaseResult[]
}

export interface ValidationInvalidationView {
  invalidated: boolean
  roundId: ValidationRoundId | null
  reason: string | null
  occurredAt: string | null
}
