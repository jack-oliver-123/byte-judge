import type {
  ProblemStatus,
  PublicationGateReason,
  PublicationView,
  ValidationStatusDetail,
} from '@/types/api'

/** 发布前置条件的三项，顺序即界面展示顺序。 */
export type PublicationRequirement = 'validation' | 'program' | 'environment'

export interface PublicationPrerequisiteInput {
  revision: number
  validation: ValidationStatusDetail | null
  hasProgram: boolean
  environmentId: string
}

export interface PublicationPrerequisiteItem {
  key: PublicationRequirement
  label: string
  met: boolean
  /** 已满足时说明依据，未满足时说明缺什么。 */
  detail: string
}

/**
 * 发布闸门在服务端做三方核对（修订号、内容指纹、语言环境），前端只能核对可观察的部分：
 * 当前修订号是否有通过轮次、是否有 Java 21 校验程序、环境标识是否已配置。
 * 这里不猜测内容指纹，指纹不一致由服务端以 CONTENT_CHANGED 拒绝。
 */
export function publicationPrerequisites(
  input: PublicationPrerequisiteInput,
): PublicationPrerequisiteItem[] {
  const validation = input.validation
  const passed = validation?.status === 'PASSED'
  const passedRevision = validation?.draftRevision ?? null
  const validationDetail = !validation
    ? '尚未读取到校验状态。'
    : passed && passedRevision === input.revision
      ? `修订号 r${input.revision} 已有通过轮次。`
      : passed && passedRevision !== null
        ? `通过的是修订号 r${passedRevision}，当前为 r${input.revision}，需要重新校验。`
        : `当前修订号 r${input.revision} 没有通过轮次（${validation.status === 'UNVERIFIED' ? '未验证' : validation.status === 'RUNNING' ? '校验中' : validation.status === 'FAILED' ? '校验失败' : '校验结果已失效'}）。`

  return [
    {
      key: 'validation',
      label: '校验通过的轮次',
      met: passed && passedRevision === input.revision,
      detail: validationDetail,
    },
    {
      key: 'program',
      label: 'Java 21 校验程序',
      met: input.hasProgram,
      detail: input.hasProgram ? '已上传校验程序。' : '尚未上传 Java 21 校验程序。',
    },
    {
      key: 'environment',
      label: '校验环境标识',
      met: input.environmentId.length > 0,
      detail: input.environmentId
        ? `发布环境为 ${input.environmentId}。`
        : '尚未配置校验环境标识（VITE_VALIDATION_ENVIRONMENT_ID），无法指定发布环境。',
    },
  ]
}

export interface PublicationGateInput extends PublicationPrerequisiteInput {
  status: ProblemStatus
  dirty: boolean
  frozen: boolean
  busy: boolean
}

export interface PublicationGate {
  canPublish: boolean
  canWithdraw: boolean
  /** 不能发布的原因，按顺序逐条展示；canPublish 为真时为空。 */
  blockers: string[]
  prerequisites: PublicationPrerequisiteItem[]
}

export function publicationGate(input: PublicationGateInput): PublicationGate {
  const prerequisites = publicationPrerequisites(input)
  const blockers: string[] = []
  if (input.status === 'PUBLISHED') blockers.push('该题已发布，如需重新发布请先下架当前版本。')
  if (input.status === 'DELETED') blockers.push('题目已删除，无法发布。')
  if (input.dirty) blockers.push('有尚未保存到服务器的修改，请先保存草稿再发布。')
  if (input.frozen) blockers.push('当前有未确认的操作或冲突，暂不能发布。')
  if (input.busy) blockers.push('正在处理上一次发布或下架请求，请等待结果。')
  for (const item of prerequisites) if (!item.met) blockers.push(`缺少${item.label}：${item.detail}`)

  return {
    canPublish: blockers.length === 0,
    canWithdraw: input.status === 'PUBLISHED' && !input.frozen && !input.busy,
    blockers,
    prerequisites,
  }
}

export type PublicationFailureAction =
  | 'reload-draft'
  | 'goto-validation'
  | 'withdraw-first'
  | 'retry'

export interface PublicationFailureContext {
  currentRevision: number
  localRevision: number
  environmentId: string
}

export interface PublicationFailure {
  reason: PublicationGateReason
  title: string
  detail: string
  action: PublicationFailureAction
}

/**
 * 五个闸门子句给五种可执行的提示：刷新草稿、去校验、换环境、先下架。
 * 服务端用同一个业务码（40910）回答，只有 reason 能区分该让管理员做哪件事。
 */
export function publicationFailure(
  reason: PublicationGateReason,
  context: PublicationFailureContext,
): PublicationFailure {
  switch (reason) {
    case 'REVISION_CHANGED':
      return {
        reason,
        title: '草稿已有新修订',
        detail: `你确认的是修订号 r${context.localRevision}，服务器当前为 r${context.currentRevision}。本次发布未生效，当前输入已保留；请重新读取草稿确认内容后再发布。`,
        action: 'reload-draft',
      }
    case 'CONTENT_CHANGED':
      return {
        reason,
        title: '内容与通过校验时不一致',
        detail:
          '修订号相同，但题面、测试数据或校验程序的指纹已变化，与通过校验的内容不再一致。本次发布未生效，当前输入已保留；请重新读取草稿后重新校验。',
        action: 'reload-draft',
      }
    case 'ENVIRONMENT_MISMATCH':
      return {
        reason,
        title: '校验环境与发布环境不一致',
        detail: `通过校验的语言或环境与本次发布的环境（${context.environmentId || '未配置'}）不同。请在发布所用的环境重新发起校验。`,
        action: 'goto-validation',
      }
    case 'VALIDATION_NOT_PASSED':
      return {
        reason,
        title: '当前修订号没有校验通过的轮次',
        detail:
          '未校验、校验失败或已失效的轮次不能作为发布依据。请在校验区块重新发起校验，全部测试点通过后再发布。',
        action: 'goto-validation',
      }
    case 'ALREADY_PUBLISHED':
      return {
        reason,
        title: '该题已在服务中',
        detail: '在服版本与本次发布的内容不一致。需要先下架当前版本，再发布这份草稿。',
        action: 'withdraw-first',
      }
  }
}

/** 发布成功的提示；`repeated` 表示幂等重放，没有产生新版本。 */
export function publicationSuccessMessage(view: PublicationView): string {
  const version = view.version
  if (!version) return '服务器未返回在服版本，请重新读取发布状态确认。'
  if (view.repeated)
    return `已是当前发布版本（V${version.versionNo}，草稿修订号 r${version.draftRevision}），本次没有产生新版本。`
  return `已发布为版本 V${version.versionNo}（草稿修订号 r${version.draftRevision}，环境 ${version.environmentId}）。`
}

/** 下架成功的提示；`repeated` 表示同一修订号的重放，没有新的状态变化。 */
export function withdrawalSuccessMessage(view: PublicationView): string {
  const version = view.version
  if (view.repeated)
    return `该题已处于未发布状态${version ? `（版本 V${version.versionNo} 已下架）` : ''}，本次没有新的变更。`
  return `已下架${version ? `版本 V${version.versionNo}` : '在服版本'}，题目回到草稿状态，可以继续编辑或删除。`
}

export type ProblemStatusTone = 'draft' | 'published' | 'withdrawn' | 'deleted'

export interface ProblemStatusTag {
  tone: ProblemStatusTone
  label: string
  note: string
}

/**
 * 下架后题目回到 DRAFT，只有 `everPublished` 能区分「已下架」与「从未发布的草稿」。
 * 列表接口（ProblemSummaryView）不返回这个字段，列表只能靠 lib/publication-history.ts
 * 里已经读到的证据补标「已下架」；没有证据的行按接口原值显示为草稿，并在提示里说明歧义。
 */
export function problemStatusTag(
  status: ProblemStatus,
  everPublished = false,
): ProblemStatusTag {
  switch (status) {
    case 'PUBLISHED':
      return { tone: 'published', label: '已发布', note: '正在服务一个不可变版本。' }
    case 'DELETED':
      return { tone: 'deleted', label: '已删除', note: '逻辑删除，历史版本保留。' }
    case 'DRAFT':
      return everPublished
        ? { tone: 'withdrawn', label: '已下架', note: '版本已下架，当前为草稿状态。' }
        : {
            tone: 'draft',
            label: '草稿',
            note: '草稿状态：尚未发布，或已下架（列表接口不返回发布历史，打开详情可确认）。',
          }
  }
}

/** 删除只允许在草稿状态；已发布必须先下架（规格 006 §3）。 */
export function deleteBlockedReason(status: ProblemStatus): string | null {
  if (status === 'DRAFT') return null
  if (status === 'PUBLISHED') return '已发布的题目需要先下架才能删除。'
  return '题目已删除。'
}

/** 下架只允许在已发布状态。 */
export function withdrawBlockedReason(status: ProblemStatus): string | null {
  if (status === 'PUBLISHED') return null
  if (status === 'DELETED') return '题目已删除，无法下架。'
  return '当前没有在服版本，无需下架。'
}

/**
 * 已发布题目在编辑页按只读处理。后端 `PATCH /draft` 目前不校验 `status='PUBLISHED'`，
 * 但测试数据与校验程序写入要求草稿状态（`lockLiveDraft`），FR-11 的「编辑已发布版本生成新草稿」
 * 也还没有实现。因此在发布版本上开放编辑只会让草稿与在服版本悄悄分叉，
 * 这里选择最保守的只读，并在页面上说明原因。
 */
export function publishedReadOnlyNote(status: ProblemStatus): string | null {
  return status === 'PUBLISHED'
    ? '该题已发布，当前编辑页为只读：本期尚未支持「编辑已发布版本生成新草稿」，需要先下架才能修改或删除。'
    : null
}

export function isDraftReadOnly(status: ProblemStatus): boolean {
  return status === 'PUBLISHED'
}
