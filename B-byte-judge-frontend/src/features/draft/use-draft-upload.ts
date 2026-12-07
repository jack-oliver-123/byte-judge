import { computed, ref, shallowRef, type Ref } from 'vue'
import { getProblem, uploadArtifact, type ArtifactUpload } from '@/api/problems'
import { ApiError, clearCsrf, csrfHeader, requestIdSuffix, writeFailure } from '@/api/http'
import { reconcile } from '@/lib/conflict'
import type { ArtifactUploadReceipt } from '@/api/problem-payload'
import type { ProblemDetail } from '@/types/api'

interface DraftUploadContext {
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

export function useDraftUpload({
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
}: DraftUploadContext) {
  const uploading = ref(false)
  const uploadMessage = ref('')
  const registeredArtifactId = ref('')
  const uploadPending = shallowRef<{
    slot: Pick<ArtifactUpload, 'kind' | 'caseOrder'>
    outcome: 'registered' | 'stale' | 'rejected' | 'unknown'
    receipt: ArtifactUploadReceipt | null
    requestId: string | null
  } | null>(null)

  function reset() {
    uploading.value = false
    uploadPending.value = null
    clearMessage()
    registeredArtifactId.value = ''
  }

  function clearMessage() {
    uploadMessage.value = ''
  }

  async function registerArtifact(value: ArtifactUpload) {
    const previous = detail.value
    if (!previous || disabled.value) return
    cacheNow()
    uploading.value = true
    uploadMessage.value = ''
    const active = beginRequest()
    const slot = { kind: value.kind, caseOrder: value.caseOrder }
    let sent = false
    try {
      const headers = await csrfHeader(csrfExpired.value)
      if (!active()) return
      csrfExpired.value = false
      sent = true
      const receipt = await uploadArtifact(previous.id, value, previous.revision, headers)
      if (!active()) return
      if (
        receipt.byteSize !== value.file.size ||
        receipt.kind !== value.kind ||
        receipt.caseOrder !== value.caseOrder ||
        receipt.displayOrder !== value.displayOrder
      )
        throw new Error('无法确认上传回执')
      uploadPending.value = { slot, outcome: 'registered', receipt, requestId: null }
    } catch (error) {
      if (!active()) return
      const failure = writeFailure(error)
      const requestId = error instanceof ApiError ? error.requestId : null
      const request = requestIdSuffix(requestId)
      if (error instanceof ApiError && error.code === 40100) {
        onLoginRequired(requestId)
        uploadMessage.value = `登录已失效。请重新登录后再上传文件。${request}`
      } else if (failure.kind === 'csrf') {
        clearCsrf()
        csrfExpired.value = true
        try {
          await csrfHeader(true)
          if (!active()) return
          csrfExpired.value = false
          uploadMessage.value = `安全凭据已更新，请手动再次上传。${request}`
        } catch (refreshError) {
          if (!active()) return
          if (refreshError instanceof ApiError && refreshError.code === 40100)
            onLoginRequired(refreshError.requestId)
          uploadMessage.value = `暂时无法更新安全凭据，请稍后手动重试上传。${request}`
        }
      } else if (
        failure.kind === 'rejected' &&
        (failure.error.code === 40300 || failure.error.code === 40400)
      ) {
        onStopped()
        uploadMessage.value =
          failure.error.code === 40300
            ? `当前账号没有管理员权限，已停止上传。${request}`
            : `题目已不存在或不可编辑，已停止上传。${request}`
      } else if (!sent) {
        uploadMessage.value = `未能获取安全凭据，请稍后手动重试上传。${request}`
      } else if (failure.kind === 'rejected') {
        if (failure.error.code === 40910 || failure.error.code === 40000) {
          const outcome = failure.error.code === 40910 ? 'stale' : 'rejected'
          uploadPending.value = { slot, outcome, receipt: null, requestId }
        } else if (failure.error.code === 41300) {
          uploadMessage.value = `单个文件不得超过 1 MiB。${request}`
        } else if (failure.error.code === 40001) {
          uploadMessage.value = `样例与隐藏数据已满 20 组，仍可补齐已有组的另一侧。${request}`
        } else {
          uploadMessage.value = `服务器拒绝登记，请检查文件后手动重试。${request}`
        }
      } else {
        uploadPending.value = { slot, outcome: 'unknown', receipt: null, requestId }
      }
    } finally {
      if (active()) {
        if (uploadPending.value) await refreshArtifacts(previous, active)
        if (active()) uploading.value = false
      }
    }
  }

  async function refreshArtifacts(previous: ProblemDetail, active: () => boolean) {
    const check = uploadPending.value
    if (!check) return
    const request = requestIdSuffix(check.requestId)
    const status = {
      registered: '已收到登记回执',
      stale: '草稿已有新修订，本次上传被拒绝',
      rejected: '服务器拒绝了本次上传',
      unknown: '上传结果待确认',
    }[check.outcome]
    uploadMessage.value = `${status}，正在读取最新清单。${request}`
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
      const artifact = result.artifacts.find(
        ({ kind, caseOrder }) => kind === check.slot.kind && caseOrder === check.slot.caseOrder,
      )
      if (
        check.receipt &&
        (outcome.kind !== 'accepted' ||
          artifact?.artifactId !== check.receipt.artifactId ||
          artifact.contentDigest !== check.receipt.contentDigest ||
          artifact.byteSize !== check.receipt.byteSize ||
          artifact.displayOrder !== check.receipt.displayOrder)
      )
        throw new Error('尚未在清单中确认文件登记')

      uploadPending.value = null
      adoptDetail(result, previous)

      if (check.receipt) {
        registeredArtifactId.value = check.receipt.artifactId
        uploadMessage.value = `文件已登记，清单已更新至修订号 ${result.revision}。`
      } else if (artifact) {
        uploadMessage.value = `${status}。修订号 ${result.revision} 的清单显示该槽位已有文件，请核对清单。${request}`
      } else {
        uploadMessage.value = `${status}。修订号 ${result.revision} 的清单中该槽位尚无文件，核对后可手动上传。${request}`
      }
    } catch (error) {
      if (!active()) return
      if (error instanceof ApiError && error.code === 40100) {
        onLoginRequired(error.requestId)
        uploadMessage.value = `${status}。登录已失效，请重新登录后查看清单。${request}`
      } else if (error instanceof ApiError && (error.code === 40300 || error.code === 40400)) {
        onStopped()
        const reason = error.code === 40300 ? '当前账号没有管理员权限' : '题目已不存在或不可编辑'
        uploadMessage.value = `${status}。${reason}，暂时无法确认清单。${request}`
      } else {
        uploadMessage.value = `${status}。暂时无法确认最新清单，请重新读取测试数据清单。${request}`
      }
    }
  }

  async function recheckArtifacts() {
    const previous = detail.value
    if (!previous || saving.value || uploading.value || authLost.value || !uploadPending.value)
      return
    const active = beginRequest()
    uploading.value = true
    try {
      await refreshArtifacts(previous, active)
    } finally {
      if (active()) uploading.value = false
    }
  }

  return {
    uploading,
    message: uploadMessage,
    registeredId: registeredArtifactId,
    needsRefresh: computed(() => uploadPending.value !== null),
    register: registerArtifact,
    recheck: recheckArtifacts,
    reset,
    clearMessage,
  }
}
