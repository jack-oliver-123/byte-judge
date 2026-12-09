import { computed, ref, shallowRef, type Ref } from 'vue'
import { deleteArtifact, getProblem, replaceArtifact, reorderArtifacts } from '@/api/problems'
import { ApiError, clearCsrf, csrfHeader, requestIdSuffix, writeFailure } from '@/api/http'
import { reconcile } from '@/lib/conflict'
import { ApiCode, errorAction, hasApiCode } from '@/lib/error-action'
import {
  assessReadback,
  buildOrderChanges,
  changeReceiptMatches,
  deletionReceiptMatches,
  replacementFileError,
  reorderReceiptMatches,
  type ArtifactOperation,
} from '@/lib/artifact-maintenance'
import type {
  ArtifactChangeReceipt,
  ArtifactDeletionReceipt,
  ArtifactOrderItem,
  ArtifactReorderReceipt,
  ProblemDetail,
} from '@/types/api'

type Receipt = ArtifactChangeReceipt | ArtifactDeletionReceipt | ArtifactReorderReceipt

interface MaintenanceContext {
  detail: Readonly<Ref<ProblemDetail | null>>
  disabled: Readonly<Ref<boolean>>
  saving: Readonly<Ref<boolean>>
  authLost: Readonly<Ref<boolean>>
  csrfExpired: Ref<boolean>
  cacheNow(): void
  beginRequest(): () => boolean
  adoptDetail(result: ProblemDetail, previous: ProblemDetail): void
  onLoginRequired(requestId: string | null): void
  onStopped(): void
}

interface MaintenancePending {
  operation: ArtifactOperation
  outcome: 'changed' | 'stale' | 'rejected' | 'unknown'
  receipt: Receipt | null
  expected: { artifactId?: string; items?: ArtifactOrderItem[] }
  requestId: string | null
}

const operationLabels: Record<ArtifactOperation, string> = {
  replace: '替换文件',
  delete: '删除测试数据',
  reorder: '调整展示顺序',
}

const outcomeLabels: Record<MaintenancePending['outcome'], string> = {
  changed: '已收到维护回执',
  stale: '草稿已有新修订，本次维护被拒绝',
  rejected: '服务器拒绝了本次维护',
  unknown: '维护结果待确认',
}

export function useArtifactMaintenance({
  detail,
  disabled,
  saving,
  authLost,
  csrfExpired,
  cacheNow,
  beginRequest,
  adoptDetail,
  onLoginRequired,
  onStopped,
}: MaintenanceContext) {
  const maintaining = ref(false)
  const message = ref('')
  const pending = shallowRef<MaintenancePending | null>(null)

  function clearMessage() {
    message.value = ''
  }

  function reset() {
    maintaining.value = false
    pending.value = null
    clearMessage()
  }

  function ready(previous: ProblemDetail | null): previous is ProblemDetail {
    return (
      !!previous &&
      !disabled.value &&
      !maintaining.value &&
      !pending.value &&
      !saving.value &&
      !authLost.value
    )
  }

  async function perform(
    operation: ArtifactOperation,
    expected: MaintenancePending['expected'],
    write: (previous: ProblemDetail, headers: Record<string, string>) => Promise<Receipt>,
    matches: (receipt: Receipt, previous: ProblemDetail) => boolean,
  ) {
    const previous = detail.value
    if (!ready(previous)) return
    cacheNow()
    maintaining.value = true
    message.value = ''
    const active = beginRequest()
    let sent = false
    try {
      const headers = await csrfHeader(csrfExpired.value)
      if (!active()) return
      csrfExpired.value = false
      sent = true
      const receipt = await write(previous, headers)
      if (!active()) return
      // A receipt that does not describe exactly this slot/revision is as uncertain as a lost
      // response: the authoritative manifest read decides the outcome.
      const confirmed = matches(receipt, previous)
      pending.value = {
        operation,
        outcome: confirmed ? 'changed' : 'unknown',
        receipt: confirmed ? receipt : null,
        expected,
        requestId: null,
      }
    } catch (error) {
      if (!active()) return
      const failure = writeFailure(error)
      const requestId = error instanceof ApiError ? error.requestId : null
      const request = requestIdSuffix(requestId)
      if (hasApiCode(error, ApiCode.Unauthenticated)) {
        onLoginRequired(requestId)
        message.value = `登录已失效。请重新登录后再${operationLabels[operation]}。${request}`
      } else if (failure.kind === 'csrf') {
        clearCsrf()
        csrfExpired.value = true
        try {
          await csrfHeader(true)
          if (!active()) return
          csrfExpired.value = false
          message.value = `安全凭据已更新，请手动再次${operationLabels[operation]}。当前输入已保留。${request}`
        } catch (refreshError) {
          if (!active()) return
          if (hasApiCode(refreshError, ApiCode.Unauthenticated))
            onLoginRequired(refreshError.requestId)
          message.value = `暂时无法更新安全凭据，请稍后手动重试${operationLabels[operation]}。${request}`
        }
      } else if (
        failure.kind === 'rejected' &&
        hasApiCode(failure.error, ApiCode.Forbidden, ApiCode.NotFound)
      ) {
        onStopped()
        message.value = `${errorAction(failure.error).message}，已停止${operationLabels[operation]}。${request}`
      } else if (!sent) {
        message.value = `未能获取安全凭据，请稍后手动重试${operationLabels[operation]}。${request}`
      } else if (failure.kind === 'rejected') {
        const action = errorAction(failure.error)
        if (action.kind === 'revision-conflict' || action.kind === 'bad-request') {
          pending.value = {
            operation,
            outcome: action.kind === 'revision-conflict' ? 'stale' : 'rejected',
            receipt: null,
            expected,
            requestId,
          }
        } else {
          message.value = `${action.message}请检查后手动重试${operationLabels[operation]}。${request}`
        }
      } else {
        pending.value = { operation, outcome: 'unknown', receipt: null, expected, requestId }
      }
    } finally {
      if (active()) {
        if (pending.value) await refreshDetail(previous, active)
        if (active()) maintaining.value = false
      }
    }
  }

  async function refreshDetail(previous: ProblemDetail, active: () => boolean) {
    const check = pending.value
    if (!check) return
    const request = requestIdSuffix(check.requestId)
    const status = outcomeLabels[check.outcome]
    const label = operationLabels[check.operation]
    message.value = `${status}，正在读取最新清单。${request}`
    try {
      const response = await getProblem(previous.id, AbortSignal.timeout(15000))
      if (!active()) return
      const outcome = reconcile(previous.revision, response, previous)
      if (
        outcome.kind === 'unknown' ||
        outcome.detail.revision < previous.revision ||
        (check.outcome === 'stale' && outcome.kind === 'stale')
      )
        throw new Error('无法确认测试数据清单')
      const result = outcome.detail
      const verdict = assessReadback(
        check.operation,
        check.receipt,
        check.expected,
        previous,
        result,
      )
      if (check.receipt && verdict !== 'confirmed') throw new Error('尚未在清单中确认测试数据改动')
      pending.value = null
      adoptDetail(result, previous)
      if (verdict === 'confirmed') {
        message.value = `${label}已确认，清单已更新至修订号 ${result.revision}。${request}`
      } else if (verdict === 'not-applied') {
        message.value = `${status}。修订号 ${result.revision} 的清单未显示本次${label}生效，请核对后手动重试。${request}`
      } else {
        message.value = `${status}。修订号 ${result.revision} 的清单已变化，请核对是否包含本次${label}。${request}`
      }
    } catch (error) {
      if (!active()) return
      if (hasApiCode(error, ApiCode.Unauthenticated)) {
        onLoginRequired(error.requestId)
        message.value = `${status}。登录已失效，请重新登录后查看清单。${request}`
      } else if (hasApiCode(error, ApiCode.Forbidden, ApiCode.NotFound)) {
        onStopped()
        message.value = `${status}。${errorAction(error).message}，暂时无法确认清单。${request}`
      } else {
        message.value = `${status}。暂时无法确认最新清单，请重新读取测试数据清单。${request}`
      }
    }
  }

  async function replace(artifactId: string, file: File | null) {
    const problemError = replacementFileError(file)
    if (problemError) {
      message.value = problemError
      return
    }
    const previous = detail.value
    if (!ready(previous) || !file) return
    const target = previous.artifacts.find((artifact) => artifact.artifactId === artifactId)
    if (!target) {
      message.value = '该测试数据已不在清单中，请重新读取清单后重试。'
      return
    }
    await perform(
      'replace',
      { artifactId },
      (current, headers) =>
        replaceArtifact(current.id, artifactId, file, current.revision, headers),
      (receipt, current) =>
        'contentDigest' in receipt && changeReceiptMatches(receipt, current, artifactId),
    )
  }

  async function remove(artifactId: string) {
    const previous = detail.value
    if (!ready(previous)) return
    if (!previous.artifacts.some((artifact) => artifact.artifactId === artifactId)) {
      message.value = '该测试数据已不在清单中，请重新读取清单后重试。'
      return
    }
    await perform(
      'delete',
      { artifactId },
      (current, headers) => deleteArtifact(current.id, artifactId, current.revision, headers),
      (receipt, current) =>
        !('contentDigest' in receipt) &&
        !('artifacts' in receipt) &&
        deletionReceiptMatches(receipt, current, artifactId),
    )
  }

  async function reorder(items: ArtifactOrderItem[]) {
    const previous = detail.value
    if (!ready(previous)) return
    const validated = buildOrderChanges(
      previous.artifacts,
      items.map((item) => ({ artifactId: item.artifactId, displayOrder: item.displayOrder })),
    )
    if (validated.error || validated.items.length === 0) {
      message.value = validated.error || '展示顺序没有变化，无需保存。'
      return
    }
    const accepted = validated.items
    await perform(
      'reorder',
      { items: accepted },
      (current, headers) => reorderArtifacts(current.id, accepted, current.revision, headers),
      (receipt, current) =>
        'artifacts' in receipt && reorderReceiptMatches(receipt, current, accepted),
    )
  }

  async function recheck() {
    const previous = detail.value
    if (!previous || !pending.value || maintaining.value || saving.value || authLost.value) return
    const active = beginRequest()
    maintaining.value = true
    try {
      await refreshDetail(previous, active)
    } finally {
      if (active()) maintaining.value = false
    }
  }

  return {
    maintaining,
    message,
    needsRefresh: computed(() => pending.value !== null),
    replace,
    remove,
    reorder,
    recheck,
    reset,
    clearMessage,
  }
}
