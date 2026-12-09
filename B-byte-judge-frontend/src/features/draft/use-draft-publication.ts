import { computed, ref, shallowRef, watch, type Ref } from 'vue'
import {
  getPublication,
  publicationConflict,
  publishProblem,
  withdrawProblem,
} from '@/api/publication'
import { ApiError, clearCsrf, csrfHeader, requestIdSuffix, writeFailure } from '@/api/http'
import { ApiCode, errorAction, hasApiCode } from '@/lib/error-action'
import {
  publicationFailure,
  publicationSuccessMessage,
  withdrawalSuccessMessage,
  type PublicationFailure,
} from '@/lib/publication'
import type { ProblemDetail, ProblemStatus, PublicationView } from '@/types/api'

type PublicationOperation = 'publish' | 'withdraw'

const operationLabels: Record<PublicationOperation, string> = {
  publish: '发布',
  withdraw: '下架',
}

interface PublicationContext {
  detail: Readonly<Ref<ProblemDetail | null>>
  dirty: Readonly<Ref<boolean>>
  disabled: Readonly<Ref<boolean>>
  csrfExpired: Ref<boolean>
  environmentId: string
  beginRequest(): () => boolean
  adoptStatus(status: ProblemStatus): void
  onLoginRequired(requestId: string | null): void
}

/**
 * 发布与下架。沿用草稿写入的既有约定：40301 只更新安全凭据并提示手动重试，
 * 409 的 `reason` 决定提示哪一种刷新，写请求失败后不自动重放，只用一次读取确认结果。
 */
export function useDraftPublication({
  detail,
  dirty,
  disabled,
  csrfExpired,
  environmentId,
  beginRequest,
  adoptStatus,
  onLoginRequired,
}: PublicationContext) {
  const state = ref<PublicationView | null>(null)
  const loading = ref(false)
  const busy = ref<PublicationOperation | null>(null)
  const message = ref('')
  const failure = shallowRef<PublicationFailure | null>(null)
  const pending = shallowRef<PublicationOperation | null>(null)
  const blocked = ref(false)
  let sequence = 0

  const served = computed(() => (state.value?.version ? state.value.version : null))

  function clearMessage() {
    message.value = ''
    failure.value = null
  }

  function reset() {
    sequence++
    state.value = null
    loading.value = false
    busy.value = null
    pending.value = null
    blocked.value = false
    clearMessage()
  }

  function requestSuffix(error: unknown): string {
    return requestIdSuffix(error instanceof ApiError ? error.requestId : null)
  }

  /** 读取当前发布状态；只读，不改变草稿。 */
  async function refresh(current: number, active: () => boolean = () => current === sequence) {
    const problem = detail.value
    if (!problem) return
    loading.value = true
    try {
      const value = await getPublication(problem.id, AbortSignal.timeout(15000))
      if (!active()) return
      state.value = value
      adoptStatus(value.problemStatus)
    } catch (error) {
      if (!active()) return
      message.value = `发布状态读取失败，页面上的发布信息可能不是最新。${requestSuffix(error)}`
    } finally {
      if (active()) loading.value = false
    }
  }

  /**
   * 写请求的结果未知时，只用一次读取回答「服务器现在服务的是不是这份内容」。
   * 不重放发布/下架请求，管理员要重试必须自己再点一次。
   */
  async function confirmOutcome(
    operation: PublicationOperation,
    previous: ProblemDetail,
    current: number,
    active: () => boolean,
    requestId: string | null,
  ) {
    const label = operationLabels[operation]
    const request = requestIdSuffix(requestId)
    try {
      const value = await getPublication(previous.id, AbortSignal.timeout(15000))
      if (!active()) return
      state.value = value
      adoptStatus(value.problemStatus)
      pending.value = null
      const version = value.version
      if (operation === 'publish') {
        const applied =
          value.problemStatus === 'PUBLISHED' &&
          version !== null &&
          version.draftRevision === previous.revision &&
          version.environmentId === environmentId
        if (applied && version)
          message.value = `发布结果已确认：服务器正在服务版本 V${version.versionNo}（草稿修订号 r${version.draftRevision}）。${request}`
        else
          message.value = `发布结果待确认：服务器当前${value.problemStatus === 'PUBLISHED' ? '仍在服务其他版本' : '没有在服版本'}，无法判断本次${label}是否已生效。请核对后手动重试。${request}`
      } else if (value.problemStatus === 'DRAFT') {
        message.value = `下架结果已确认：题目已回到草稿状态${version ? `（版本 V${version.versionNo}）` : ''}。${request}`
      } else {
        message.value = `下架结果待确认：服务器仍显示已发布，无法判断本次${label}是否已生效。请核对后手动重试。${request}`
      }
    } catch (error) {
      if (!active()) return
      message.value = `${label}结果仍待确认：暂时无法读取发布状态。系统不会自动重试，请核对后手动操作。${request}`
      if (hasApiCode(error, ApiCode.Unauthenticated)) onLoginRequired(error.requestId)
    }
  }

  async function perform(operation: PublicationOperation) {
    const previous = detail.value
    if (!previous || busy.value || disabled.value || blocked.value) return
    if (operation === 'publish' && (previous.status !== 'DRAFT' || dirty.value)) return
    if (operation === 'withdraw' && previous.status !== 'PUBLISHED') return
    const current = sequence
    const active = beginRequest()
    busy.value = operation
    clearMessage()
    pending.value = null
    let sent = false
    const label = operationLabels[operation]
    try {
      const headers = await csrfHeader(csrfExpired.value)
      if (!active()) return
      csrfExpired.value = false
      sent = true
      const result =
        operation === 'publish'
          ? await publishProblem(
              previous.id,
              { expectedRevision: previous.revision, language: 'JAVA_21', environmentId },
              headers,
            )
          : await withdrawProblem(previous.id, previous.revision, headers)
      if (!active()) return
      state.value = result
      adoptStatus(result.problemStatus)
      message.value =
        operation === 'publish'
          ? publicationSuccessMessage(result)
          : withdrawalSuccessMessage(result)
    } catch (error) {
      if (!active()) return
      const suffix = requestSuffix(error)
      const failureKind = writeFailure(error)
      const conflict = publicationConflict(error)
      if (hasApiCode(error, ApiCode.Unauthenticated)) {
        onLoginRequired(error.requestId)
        message.value = `登录已失效，本次${label}未生效。请重新登录后返回本页。${suffix}`
      } else if (conflict) {
        failure.value = publicationFailure(conflict.reason, {
          currentRevision: conflict.currentRevision,
          localRevision: previous.revision,
          environmentId,
        })
        // 闸门拒绝说明服务器状态与本页不一致：重新读取发布状态，但不动草稿输入。
        void refresh(sequence)
      } else if (failureKind.kind === 'csrf') {
        clearCsrf()
        csrfExpired.value = true
        try {
          await csrfHeader(true)
          if (!active()) return
          csrfExpired.value = false
          message.value = `安全凭据已更新，请手动再次${label}。${suffix}`
        } catch (refreshError) {
          if (!active()) return
          if (hasApiCode(refreshError, ApiCode.Unauthenticated))
            onLoginRequired(refreshError.requestId)
          message.value = `暂时无法更新安全凭据，请稍后手动重试${label}。${suffix}`
        }
      } else if (
        failureKind.kind === 'rejected' &&
        hasApiCode(error, ApiCode.Forbidden, ApiCode.NotFound)
      ) {
        blocked.value = true
        message.value = `${errorAction(error).message}，已停止${label}。${suffix}`
      } else if (failureKind.kind === 'rejected' && error instanceof ApiError) {
        message.value = `${error.message || `服务器拒绝了本次${label}，请稍后重试。`}${suffix}`
      } else if (!sent) {
        message.value = `${label}请求未送达：未能获取安全凭据，本次没有向服务器发出请求。请稍后手动重试。${suffix}`
      } else {
        pending.value = operation
        message.value = `${label}结果待确认：网络或服务异常，无法判断本次${label}是否已被服务器接受。不会自动重试，正在读取一次发布状态。${suffix}`
        await confirmOutcome(
          operation,
          previous,
          current,
          active,
          error instanceof ApiError ? error.requestId : null,
        )
      }
    } finally {
      if (active()) busy.value = null
    }
  }

  async function recheck() {
    const operation = pending.value
    const previous = detail.value
    if (!operation || !previous || busy.value || loading.value) return
    const current = sequence
    const active = beginRequest()
    await confirmOutcome(operation, previous, current, active, null)
  }

  // 只有曾经发布过的题目才有版本信息可读：从未发布的草稿没有在服版本，
  // 直接给空状态即可，不为它多发一次请求。发布/下架成功后由响应回填状态。
  watch(
    () => detail.value?.id,
    (id) => {
      sequence++
      pending.value = null
      blocked.value = false
      clearMessage()
      state.value = null
      const problem = detail.value
      const worthReading = !!problem && (problem.status === 'PUBLISHED' || problem.everPublished)
      if (id && worthReading) void refresh(sequence)
    },
    { immediate: true },
  )

  return {
    state,
    served,
    loading,
    busy,
    message,
    failure,
    needsConfirm: computed(() => pending.value !== null),
    blocked,
    publish: () => perform('publish'),
    withdraw: () => perform('withdraw'),
    recheck,
    refresh,
    reset,
    clearMessage,
  }
}
