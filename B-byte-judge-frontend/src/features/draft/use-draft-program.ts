import { computed, ref, shallowRef, type Ref } from 'vue'
import { getProblem } from '@/api/problems'
import { deleteProgram, replaceProgram, uploadProgram } from '@/api/programs'
import { PROGRAM_LANGUAGE, programFileError } from '@/api/program-payload'
import { ApiError, clearCsrf, csrfHeader, requestIdSuffix, writeFailure } from '@/api/http'
import { reconcile } from '@/lib/conflict'
import { ApiCode, errorAction, hasApiCode } from '@/lib/error-action'
import type { DraftProgramView, ProblemDetail, ProgramReceipt } from '@/types/api'

type ProgramOperation = 'upload' | 'replace' | 'delete'

interface ProgramContext {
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

interface ProgramPending {
  operation: ProgramOperation
  outcome: 'changed' | 'stale' | 'rejected' | 'unknown'
  receipt: ProgramReceipt | null
  requestId: string | null
}

const operationLabels: Record<ProgramOperation, string> = {
  upload: '上传校验程序',
  replace: '替换校验程序',
  delete: '删除校验程序',
}

const outcomeLabels: Record<ProgramPending['outcome'], string> = {
  changed: '已收到校验程序回执',
  stale: '草稿已有新修订，本次操作被拒绝',
  rejected: '服务器拒绝了本次操作',
  unknown: '操作结果待确认',
}

/**
 * 校验程序的首次上传、替换与删除。沿用测试数据上传的既有约定：
 * 40301 只更新安全凭据并提示手动重试，409 保留当前输入交给对照，
 * 回执与随后的权威读取都要能对上，否则算「结果待确认」而不是成功。
 */
export function useDraftProgram({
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
}: ProgramContext) {
  const uploading = ref(false)
  const message = ref('')
  const pending = shallowRef<ProgramPending | null>(null)

  const current = computed<DraftProgramView | null>(
    () => detail.value?.programs.find((program) => program.language === PROGRAM_LANGUAGE) ?? null,
  )

  function clearMessage() {
    message.value = ''
  }

  function reset() {
    uploading.value = false
    pending.value = null
    clearMessage()
  }

  function ready(previous: ProblemDetail | null): previous is ProblemDetail {
    return (
      !!previous &&
      !disabled.value &&
      !uploading.value &&
      !pending.value &&
      !saving.value &&
      !authLost.value
    )
  }

  function receiptMatches(
    operation: ProgramOperation,
    receipt: ProgramReceipt,
    previous: ProblemDetail,
    file: File | null,
  ): boolean {
    if (receipt.language !== PROGRAM_LANGUAGE) return false
    if (receipt.revision !== previous.revision + 1) return false
    if (operation === 'delete') return true
    return !!file && receipt.byteSize === file.size
  }

  async function perform(
    operation: ProgramOperation,
    file: File | null,
    write: (previous: ProblemDetail, headers: Record<string, string>) => Promise<ProgramReceipt>,
  ) {
    const previous = detail.value
    if (!ready(previous)) return
    cacheNow()
    uploading.value = true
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
      // 回执对不上就当作结果未知：后面的权威读取才决定成败。
      const confirmed = receiptMatches(operation, receipt, previous, file)
      pending.value = {
        operation,
        outcome: confirmed ? 'changed' : 'unknown',
        receipt: confirmed ? receipt : null,
        requestId: null,
      }
    } catch (error) {
      if (!active()) return
      const failure = writeFailure(error)
      const requestId = error instanceof ApiError ? error.requestId : null
      const request = requestIdSuffix(requestId)
      const label = operationLabels[operation]
      if (hasApiCode(error, ApiCode.Unauthenticated)) {
        onLoginRequired(requestId)
        message.value = `登录已失效。请重新登录后再${label}。${request}`
      } else if (failure.kind === 'csrf') {
        clearCsrf()
        csrfExpired.value = true
        try {
          await csrfHeader(true)
          if (!active()) return
          csrfExpired.value = false
          message.value = `安全凭据已更新，请手动再次${label}。当前选择已保留。${request}`
        } catch (refreshError) {
          if (!active()) return
          if (hasApiCode(refreshError, ApiCode.Unauthenticated))
            onLoginRequired(refreshError.requestId)
          message.value = `暂时无法更新安全凭据，请稍后手动重试${label}。${request}`
        }
      } else if (
        failure.kind === 'rejected' &&
        hasApiCode(failure.error, ApiCode.Forbidden, ApiCode.NotFound)
      ) {
        onStopped()
        message.value = `${errorAction(failure.error).message}，已停止${label}。${request}`
      } else if (!sent) {
        message.value = `未能获取安全凭据，请稍后手动重试${label}。${request}`
      } else if (failure.kind === 'rejected') {
        const action = errorAction(failure.error)
        if (action.kind === 'revision-conflict' || action.kind === 'bad-request') {
          pending.value = {
            operation,
            outcome: action.kind === 'revision-conflict' ? 'stale' : 'rejected',
            receipt: null,
            requestId,
          }
        } else {
          message.value = `${action.message}请检查文件后手动重试${label}。${request}`
        }
      } else {
        pending.value = { operation, outcome: 'unknown', receipt: null, requestId }
      }
    } finally {
      if (active()) {
        if (pending.value) await refreshProgram(previous, active)
        if (active()) uploading.value = false
      }
    }
  }

  async function refreshProgram(previous: ProblemDetail, active: () => boolean) {
    const check = pending.value
    if (!check) return
    const request = requestIdSuffix(check.requestId)
    const status = outcomeLabels[check.outcome]
    message.value = `${status}，正在读取最新校验程序信息。${request}`
    try {
      const response = await getProblem(previous.id, AbortSignal.timeout(15000))
      if (!active()) return
      const outcome = reconcile(previous.revision, response, previous)
      if (
        outcome.kind === 'unknown' ||
        outcome.detail.revision < previous.revision ||
        (check.outcome === 'stale' && outcome.kind === 'stale')
      )
        throw new Error('无法确认校验程序')
      const result = outcome.detail
      const stored = result.programs.find((program) => program.language === PROGRAM_LANGUAGE)
      const applied =
        check.operation === 'delete'
          ? !stored
          : !!check.receipt &&
            !!stored &&
            stored.contentDigest === check.receipt.contentDigest &&
            stored.byteSize === check.receipt.byteSize
      if (check.receipt && !applied) throw new Error('尚未在草稿中确认校验程序')

      pending.value = null
      adoptDetail(result, previous)

      if (applied) {
        message.value =
          check.operation === 'delete'
            ? `校验程序已删除，槽位已释放，草稿已更新至修订号 ${result.revision}。`
            : `校验程序已保存，草稿已更新至修订号 ${result.revision}。`
      } else if (stored) {
        message.value = `${status}。修订号 ${result.revision} 的草稿已有校验程序，请核对后手动重试。${request}`
      } else {
        message.value = `${status}。修订号 ${result.revision} 的草稿没有校验程序，核对后可手动上传。${request}`
      }
    } catch (error) {
      if (!active()) return
      if (hasApiCode(error, ApiCode.Unauthenticated)) {
        onLoginRequired(error.requestId)
        message.value = `${status}。登录已失效，请重新登录后查看校验程序。${request}`
      } else if (hasApiCode(error, ApiCode.Forbidden, ApiCode.NotFound)) {
        onStopped()
        message.value = `${status}。${errorAction(error).message}，暂时无法确认校验程序。${request}`
      } else {
        message.value = `${status}。暂时无法确认最新校验程序，请重新读取草稿。${request}`
      }
    }
  }

  async function upload(file: File | null) {
    const problemError = programFileError(file)
    if (problemError) {
      message.value = problemError
      return
    }
    const previous = detail.value
    if (!ready(previous) || !file) return
    if (previous.programs.some((program) => program.language === PROGRAM_LANGUAGE)) {
      message.value = '该草稿已有校验程序，请使用替换，或先删除再上传。'
      return
    }
    await perform('upload', file, (currentDetail, headers) =>
      uploadProgram(currentDetail.id, file, currentDetail.revision, headers),
    )
  }

  async function replace(file: File | null) {
    const problemError = programFileError(file)
    if (problemError) {
      message.value = problemError
      return
    }
    const previous = detail.value
    if (!ready(previous) || !file) return
    if (!previous.programs.some((program) => program.language === PROGRAM_LANGUAGE)) {
      message.value = '该草稿还没有校验程序，请先上传。'
      return
    }
    await perform('replace', file, (currentDetail, headers) =>
      replaceProgram(currentDetail.id, file, currentDetail.revision, headers),
    )
  }

  async function remove() {
    const previous = detail.value
    if (!ready(previous)) return
    if (!previous.programs.some((program) => program.language === PROGRAM_LANGUAGE)) {
      message.value = '该草稿没有可删除的校验程序。'
      return
    }
    await perform('delete', null, (currentDetail, headers) =>
      deleteProgram(currentDetail.id, currentDetail.revision, headers),
    )
  }

  async function recheck() {
    const previous = detail.value
    if (!previous || !pending.value || uploading.value || saving.value || authLost.value) return
    const active = beginRequest()
    uploading.value = true
    try {
      await refreshProgram(previous, active)
    } finally {
      if (active()) uploading.value = false
    }
  }

  return {
    uploading,
    message,
    needsRefresh: computed(() => pending.value !== null),
    current,
    upload,
    replace,
    remove,
    recheck,
    reset,
    clearMessage,
  }
}
