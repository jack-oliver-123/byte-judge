import { computed, onScopeDispose, reactive, ref, shallowRef, watch } from 'vue'
import { draftConflictDetail, getProblem, saveProblem, type DraftFields } from '@/api/problems'
import {
  ApiError,
  InvalidPayloadError,
  clearCsrf,
  csrfHeader,
  requestIdSuffix,
  writeFailure,
} from '@/api/http'
import type { AuthIdentity, ProblemDetail } from '@/types/api'
import {
  clearDraftCaches,
  readDraftCache,
  removeDraftCache,
  writeDraftCache,
} from '@/lib/draft-cache'
import {
  baselineAfterMerge,
  formSignature,
  reconcile,
  reconcileCacheRevision,
} from '@/lib/conflict'
import { ApiCode, errorAction, hasApiCode } from '@/lib/error-action'
import { canUpload, isFrozen, statusText, toDraftViewState } from '@/lib/draft-state'
import type { EditingLeaveState } from '@/lib/editing-guard'
import {
  emptyForm,
  fieldsFromForm,
  formFromFields,
  fieldLabels,
  sameFields,
  displayFieldValue,
  type FieldKey,
  type DraftForm,
  type FieldErrors,
} from '@/lib/problem-fields'

import { useDraftUpload } from './use-draft-upload'
import { useArtifactMaintenance } from './use-artifact-maintenance'
import { useDraftProgram } from './use-draft-program'
import { useDraftPublication } from './use-draft-publication'

interface DraftSessionAuth {
  readonly identity: AuthIdentity | null
  readonly leaving: boolean
  restore(): Promise<boolean>
}

interface DraftSessionOptions {
  /** 发布环境标识，由部署配置注入；缺省时发布前置条件不满足。 */
  environmentId?: string
}

export function useDraftSession(auth: DraftSessionAuth, options: DraftSessionOptions = {}) {
  const environmentId = options.environmentId ?? ''
  const detail = ref<ProblemDetail | null>(null)
  const loading = ref(true)
  const saving = ref(false)
  const stopped = ref(false)
  const csrfExpired = ref(false)
  const message = ref('')
  const saved = ref(false)
  const errors = ref<FieldErrors>({})
  const form = reactive<DraftForm>(emptyForm())
  const conflict = ref<{
    local: DraftFields
    localRevision: number
    server: ProblemDetail
    reviewed: ProblemDetail | null
  } | null>(null)
  const cacheNotice = ref('')
  const cached = ref(false)
  const cacheBlocked = ref(false)
  const copied = ref('')
  const restore = shallowRef<{
    form: DraftForm
    draft: { revision: number; updatedAt: string }
    reviewed: ProblemDetail
  } | null>(null)
  const copyFallback = ref(false)
  const pending = shallowRef<{
    request: DraftFields
    problemId: string
    requestId: string | null
  } | null>(null)
  const authLost = ref(false)
  const verifying = ref(false)
  const restoredRevision = ref<number | null>(null)
  const incompatible = ref<DraftForm | null>(null)
  let cacheTimer: number | undefined
  let cacheFailure = ''
  const baseline = ref('')
  let sequence = 0

  const dirty = computed(() => detail.value !== null && formSignature(form) !== baseline.value)
  const currentFields = computed<DraftFields | null>(() => {
    const value = fieldsFromForm(form)
    return value.fields
  })
  const copyText = computed(() => {
    if (incompatible.value)
      return `题号：${detail.value?.problemNo ?? '—'}（不兼容的暂存，仅供复制）\n${Object.entries(
        incompatible.value,
      )
        .map(
          ([key, value]) =>
            `${fieldLabels[key as FieldKey]}：${Array.isArray(value) ? JSON.stringify(value) : value}`,
        )
        .join('\n')}`
    if (conflict.value)
      return `题号：${detail.value?.problemNo ?? '—'}\n${Object.entries(conflict.value.local)
        .map(
          ([key, value]) =>
            `${fieldLabels[key as FieldKey]}：${displayFieldValue(key as FieldKey, value)}`,
        )
        .join('\n')}`
    const value = currentFields.value
    const lines = [`题号：${detail.value?.problemNo ?? '—'}`]
    if (value) {
      for (const key of Object.keys(fieldLabels) as FieldKey[]) {
        lines.push(
          `${fieldLabels[key]}：${key === 'tags' ? (value.tags ?? []).join('\n    ') : displayFieldValue(key, value[key])}`,
        )
      }
    } else {
      lines.push('（当前输入未通过字段校验，以下为原始文本）')
      for (const [key, text] of Object.entries(form))
        lines.push(`${key}：${Array.isArray(text) ? JSON.stringify(text) : text}`)
    }
    return lines.join('\n')
  })
  const signals = computed(() => ({
    saving: saving.value,
    uploading: uploads.uploading.value,
    pending: pending.value !== null,
    authLost: authLost.value,
    conflict: conflict.value !== null,
    restore: restore.value !== null,
    stopped: stopped.value,
    dirty: dirty.value,
    saved: saved.value,
    incompatible: incompatible.value !== null,
    cached: cached.value,
    cacheBlocked: cacheBlocked.value,
    uploadPending: uploads.needsRefresh.value,
    maintaining: maintenance.maintaining.value,
    maintenancePending: maintenance.needsRefresh.value,
    programUploading: program.uploading.value,
    programPending: program.needsRefresh.value,
    detailRevision: detail.value?.revision ?? null,
    restoredRevision: restoredRevision.value,
  }))
  const viewState = computed(() => toDraftViewState(signals.value))
  const status = computed(() => statusText(viewState.value))
  const frozen = computed(() => isFrozen(viewState.value))
  const uploadDisabled = computed(() => !canUpload(viewState.value))

  function install(value: ProblemDetail) {
    detail.value = value
    Object.assign(form, formFromFields(value))
    baseline.value = formSignature(form)
    uploads.clearMessage()
    maintenance.clearMessage()
    program.clearMessage()
    conflict.value = null
    restore.value = null
    pending.value = null
    restoredRevision.value = null
    incompatible.value = null
  }

  function describe(error: unknown) {
    if (!(error instanceof ApiError))
      return '无法确认服务器是否已保存。请保留当前输入，先重试确认服务器内容。'
    const { kind, message } = errorAction(error)
    const suffix = requestIdSuffix(error.requestId)
    switch (kind) {
      case 'bad-request':
        return `${message}字段内容，请检查输入后手动重试。${suffix}`
      case 'login-required':
        return `${message}，已停止保存。请保留输入后重新登录。${suffix}`
      case 'forbidden':
      case 'not-found':
        return `${message}，已停止保存。${suffix}`
      case 'csrf':
        return `${message}，当前输入已保留。请重试保存。${suffix}`
      case 'revision-conflict':
        return `服务器${message}，已停止保存。当前输入已保留，请复制后对照服务器内容。${suffix}`
      case 'case-limit':
      case 'payload-too-large':
        return `${message}${suffix}`
      default:
        return `请求未完成，请保留输入。${suffix}`
    }
  }

  async function load(problemId: string) {
    const current = ++sequence
    window.clearTimeout(cacheTimer)
    cacheTimer = undefined
    loading.value = true
    detail.value = null
    uploads.reset()
    maintenance.reset()
    program.reset()
    saving.value = false
    verifying.value = false
    stopped.value = false
    csrfExpired.value = false
    saved.value = false
    message.value = ''
    errors.value = {}
    restore.value = null
    copied.value = ''
    cached.value = false
    cacheBlocked.value = false
    cacheNotice.value = ''
    cacheFailure = ''
    incompatible.value = null
    pending.value = null
    conflict.value = null
    authLost.value = false
    restoredRevision.value = null
    const owner = auth.identity?.userId
    try {
      if (!(await auth.restore())) {
        if (current !== sequence) return
        authLost.value = true
        throw new ApiError(401, ApiCode.Unauthenticated, null, '当前身份验证失败')
      }
      if (current !== sequence || owner !== auth.identity?.userId) return
      const value = await getProblem(problemId)
      if (current !== sequence || owner !== auth.identity?.userId) return
      if (value.id !== problemId) throw new Error('草稿响应格式异常')
      install(value)
      if (!owner) return
      const cached = readDraftCache(owner, value.id, {
        problemNo: value.problemNo,
        draftId: value.draftId,
        revision: value.revision,
        fields: value,
      })
      if (cached.kind === 'unavailable' || cached.kind === 'corrupt') {
        cacheNotice.value = cached.message
        cacheBlocked.value = true
        copyFallback.value = true
      } else if (cached.kind === 'synced') {
        cacheNotice.value = '本标签页暂存内容与服务器一致，已清理冗余暂存。'
      } else if (cached.kind === 'identity-mismatch') {
        cacheNotice.value = cached.message
        cacheBlocked.value = true
        incompatible.value = cached.draft.form
        copyFallback.value = true
      } else if (cached.kind === 'same-revision') {
        restore.value = {
          form: cached.draft.form,
          draft: { revision: cached.draft.revision, updatedAt: cached.draft.updatedAt },
          reviewed: value,
        }
      } else if (cached.kind === 'revision-changed') {
        const { draft } = cached
        const outcome = reconcileCacheRevision(draft.revision, value, {
          id: draft.problemId,
          draftId: draft.draftId,
        })
        const fields = fieldsFromForm(draft.form).fields
        if (fields && outcome.kind !== 'unknown')
          openConflict(fields, draft.revision, outcome.detail)
        else restore.value = { form: draft.form, draft, reviewed: value }
      }
    } catch (error) {
      if (current === sequence) {
        if (hasApiCode(error, ApiCode.Unauthenticated)) {
          authLost.value = true
          message.value = '登录已失效，无法读取草稿。请重新登录后返回本页。'
        } else {
          message.value =
            error instanceof ApiError && !(error instanceof InvalidPayloadError)
              ? describe(error)
              : '草稿读取失败，请稍后重试。'
        }
      }
    } finally {
      if (current === sequence) loading.value = false
    }
  }

  function fields(): DraftFields | null {
    const result = fieldsFromForm(form)
    errors.value = result.errors
    return result.fields
  }

  function cacheNow() {
    window.clearTimeout(cacheTimer)
    cacheTimer = undefined
    const owner = auth.identity?.userId
    const current = detail.value
    if (!owner || !current || auth.leaving || restore.value || incompatible.value) return
    const source = conflict.value ? formFromFields(conflict.value.local) : { ...form }
    if (!dirty.value && !conflict.value && !pending.value && restoredRevision.value === null) {
      removeDraftCache(owner, current.id)
      if (!cacheBlocked.value) {
        cacheFailure = ''
        cacheNotice.value = ''
      }
      cached.value = false
      return
    }
    const failure = writeDraftCache({
      userId: owner,
      problemId: current.id,
      problemNo: current.problemNo,
      draftId: current.draftId,
      revision: conflict.value?.localRevision ?? restoredRevision.value ?? current.revision,
      form: source,
      updatedAt: current.updatedAt ?? '',
    })
    if (failure) {
      cacheFailure = failure
      cacheNotice.value = failure
      cached.value = false
      cacheBlocked.value = true
      copyFallback.value = true
    } else {
      cached.value = true
      cacheBlocked.value = false
      if (!cacheFailure) return
      cacheFailure = ''
      cacheNotice.value = ''
      copied.value = '本标签页暂存已恢复可用。'
    }
  }

  function restoreDraft() {
    if (!restore.value) return
    restoredRevision.value = restore.value.draft.revision
    Object.assign(form, restore.value.form)
    restore.value = null
    saved.value = false
    message.value =
      restoredRevision.value !== detail.value?.revision
        ? '暂存基于不同修订，请先修正无效输入，再点击保存进入差异对照。不会直接提交。'
        : '已恢复本标签页暂存内容，尚未保存到服务器。请检查后手动保存。'
    cacheNotice.value = ''
    cacheNow()
  }

  function discardRestore() {
    const owner = auth.identity?.userId
    if (owner && detail.value) removeDraftCache(owner, detail.value.id)
    restore.value = null
    message.value = '已放弃本标签页暂存，当前显示服务器内容。'
  }

  function discardIncompatible() {
    if (auth.identity && detail.value) removeDraftCache(auth.identity.userId, detail.value.id)
    incompatible.value = null
    cacheBlocked.value = false
    cacheNotice.value = ''
    cacheFailure = ''
    cacheNow()
  }

  async function copyAll(writeText: (text: string) => Promise<void>) {
    try {
      await writeText(copyText.value)
      copied.value = '已复制全部编辑字段。'
    } catch {
      copyFallback.value = true
      copied.value = '无法访问剪贴板，请在下方文本框中全选并复制。'
    }
  }

  async function save() {
    if (!detail.value || frozen.value || stopped.value || conflict.value || !dirty.value) return
    const value = fields()
    if (!value) return 'invalid'
    if (restoredRevision.value !== null && restoredRevision.value !== detail.value.revision) {
      openConflict(value, restoredRevision.value, detail.value)
      return
    }
    cacheNow()
    saving.value = true
    message.value = ''
    const previous = detail.value
    const owner = auth.identity?.userId
    const current = sequence
    try {
      const headers = await csrfHeader(csrfExpired.value)
      if (current !== sequence || owner !== auth.identity?.userId) return
      const result = await saveProblem(previous.id, value, previous.revision, headers)
      if (current !== sequence || owner !== auth.identity?.userId) return
      const outcome = reconcile(previous.revision, result, previous)
      if (outcome.kind !== 'accepted') throw new Error('无法确认保存响应')
      install(outcome.detail)
      if (owner) removeDraftCache(owner, outcome.detail.id)
      cacheNotice.value = ''
      cacheFailure = ''
      saved.value = true
    } catch (error) {
      if (current !== sequence || owner !== auth.identity?.userId) return
      const failure = writeFailure(error)
      const outcome = reconcile(previous.revision, draftConflictDetail(error), previous)
      if (outcome.kind !== 'unknown') {
        openConflict(value, previous.revision, outcome.detail)
      } else if (hasApiCode(error, ApiCode.Unauthenticated)) {
        openLoginRequired(error.requestId)
      } else if (failure.kind === 'csrf') {
        clearCsrf()
        csrfExpired.value = true
        stopped.value = false
        const request = requestIdSuffix(failure.error.requestId)
        try {
          await csrfHeader(true)
          if (current !== sequence || owner !== auth.identity?.userId) return
          csrfExpired.value = false
          message.value = `安全校验已失效，安全凭据已更新。当前输入已保留，请手动重试保存。${request}`
        } catch {
          if (current !== sequence || owner !== auth.identity?.userId) return
          message.value = `安全校验已失效，且暂时无法更新安全凭据。当前输入已保留，请稍后手动重试保存。${request}`
        }
      } else if (
        failure.kind === 'rejected' &&
        hasApiCode(error, ApiCode.Forbidden, ApiCode.NotFound)
      ) {
        clearCsrf()
        stopped.value = true
        message.value = describe(error)
        copyFallback.value = true
      } else if (failure.kind === 'unknown') {
        clearCsrf()
        stopped.value = true
        copyFallback.value = true
        await beginPending(
          value,
          previous,
          error instanceof ApiError ? error.requestId : null,
          current,
          owner,
        )
      } else {
        clearCsrf()
        message.value = describe(error)
        stopped.value = failure.error.status !== 400
      }
    } finally {
      if (current === sequence) saving.value = false
    }
  }

  function openConflict(local: DraftFields, localRevision: number, server: ProblemDetail) {
    clearCsrf()
    stopped.value = false
    message.value = ''
    authLost.value = false
    pending.value = null
    conflict.value = { local, localRevision, server, reviewed: null }
    cacheNow()
  }

  function openLoginRequired(requestId: string | null) {
    clearCsrf()
    stopped.value = true
    authLost.value = true
    pending.value = null
    cacheNow()
    if (cacheBlocked.value) copyFallback.value = true
    message.value = `登录已失效，已停止保存。${
      cacheBlocked.value
        ? '当前输入未能暂存到本标签页，请先复制全部字段。'
        : '输入已暂存到本标签页。'
    }请重新登录后返回本页恢复。${requestIdSuffix(requestId)}`
  }

  function onValidationConflict(problemId: string, requestId: string | null) {
    const suffix = requestIdSuffix(requestId)
    if (dirty.value) {
      message.value = `草稿已有新修订，校验请求未生效。请先保存并处理修订冲突后再校验。${suffix}`
      return
    }
    message.value = ''
    void load(problemId)
  }

  async function beginPending(
    request: DraftFields,
    previous: ProblemDetail,
    requestId: string | null,
    current: number,
    owner: string | undefined,
  ) {
    pending.value = { request, problemId: previous.id, requestId }
    message.value = `保存结果待确认：网络或服务异常，无法判断本次保存是否已被服务器接受。不会自动重发原保存请求，正在先读取服务器内容。${requestIdSuffix(requestId)}`
    await verifyPending(previous, current, owner)
  }

  async function verifyPending(
    previous: ProblemDetail,
    current: number,
    owner: string | undefined,
  ) {
    const snapshot = pending.value
    if (!snapshot) return
    verifying.value = true
    const { requestId } = snapshot
    try {
      const response = await getProblem(snapshot.problemId)
      if (current !== sequence || owner !== auth.identity?.userId || !pending.value) return
      const outcome = reconcile(previous.revision, response, {
        id: snapshot.problemId,
        draftId: previous.draftId,
      })
      if (outcome.kind === 'unknown' || outcome.detail.revision < previous.revision)
        throw new Error('无法确认服务器内容')
      const result = outcome.detail
      pending.value = null
      if (sameFields(result, snapshot.request)) {
        rebase(result)
        saved.value = false
        if (owner) removeDraftCache(owner, result.id)
        cached.value = false
        cacheBlocked.value = false
        message.value = `已与服务器同步：服务器当前内容与本次提交的字段一致，但不代表该次请求一定已被接受。修订号为 ${result.revision}，请按需继续编辑。`
      } else if (result.revision === previous.revision) {
        detail.value = result
        stopped.value = false
        saved.value = false
        message.value = `服务器仍为修订号 ${result.revision}，内容与本次提交不同，未确认本次保存生效。当前输入已保留，请手动重试保存。`
      } else {
        openConflict(snapshot.request, previous.revision, result)
      }
    } catch (error) {
      if (current !== sequence || owner !== auth.identity?.userId || !pending.value) return
      stopped.value = true
      if (hasApiCode(error, ApiCode.Unauthenticated)) {
        authLost.value = true
        message.value = `登录已失效，无法确认保存结果。${
          cacheBlocked.value ? '请先复制全部字段，' : '输入已暂存，'
        }重新登录后返回本页继续确认。${requestIdSuffix(requestId)}`
      } else if (hasApiCode(error, ApiCode.Forbidden, ApiCode.NotFound)) {
        message.value = `${describe(error)} 保存结果仍待确认，请复制需要保留的内容。`
      } else {
        message.value = `保存结果仍待确认：暂时无法读取服务器内容。当前输入已保留，编辑和保存已暂停；可重新确认结果、复制全部字段或经提醒离开。${requestIdSuffix(requestId)}`
      }
    } finally {
      if (current === sequence) verifying.value = false
    }
  }

  function rebase(value: ProblemDetail) {
    detail.value = value
    baseline.value = formSignature(form)
    conflict.value = null
    pending.value = null
    stopped.value = false
  }

  function recheckPending() {
    if (!pending.value || !detail.value || saving.value || verifying.value) return
    return verifyPending(detail.value, sequence, auth.identity?.userId)
  }

  function confirmMerge(merged: DraftFields, server: ProblemDetail) {
    if (!detail.value || !conflict.value) return
    const installed = formFromFields(server)
    const synced = sameFields(merged, server)
    Object.assign(form, formFromFields(merged))
    baseline.value = baselineAfterMerge(synced, form, installed)
    restoredRevision.value = null
    uploads.clearMessage()
    maintenance.clearMessage()
    program.clearMessage()
    detail.value = server
    conflict.value = null
    stopped.value = false
    saved.value = false
    message.value = synced
      ? `合并结果与服务器修订号 ${server.revision} 完全一致，已与服务器同步，无需再次保存。`
      : `已采用服务器修订号 ${server.revision} 作为基线。请检查表单后手动保存。`
    cacheNow()
  }

  function discardConflict(server: ProblemDetail) {
    if (!detail.value) return
    Object.assign(form, formFromFields(server))
    baseline.value = formSignature(form)
    restoredRevision.value = null
    uploads.clearMessage()
    maintenance.clearMessage()
    program.clearMessage()
    detail.value = server
    conflict.value = null
    stopped.value = false
    saved.value = false
    message.value = `已放弃本地修改并采用服务器修订号 ${server.revision}。`
    const owner = auth.identity?.userId
    if (owner) removeDraftCache(owner, server.id)
    cacheNotice.value = ''
    cacheFailure = ''
  }

  function beginRequest() {
    const current = sequence
    const owner = auth.identity?.userId
    return () => current === sequence && owner === auth.identity?.userId
  }

  function adoptArtifactDetail(result: ProblemDetail, previous: ProblemDetail) {
    stopped.value = false
    const serverSignature = formSignature(formFromFields(result))
    if (serverSignature === baseline.value) {
      detail.value = result
      restoredRevision.value = null
    } else if (!dirty.value) {
      install(result)
      saved.value = false
    } else if (currentFields.value) {
      openConflict(currentFields.value, previous.revision, result)
    } else {
      // Keep invalid raw input until it can enter the existing revision review on save.
      restoredRevision.value = previous.revision
      detail.value = result
      baseline.value = serverSignature
      message.value = '服务器已修改草稿。请修正当前输入，再点击保存进入差异对照。'
    }
    cacheNow()
  }

  const uploads = useDraftUpload({
    detail,
    disabled: uploadDisabled,
    saving,
    authLost,
    csrfExpired,
    cacheNow,
    beginRequest,
    adoptDetail: adoptArtifactDetail,
    onLoginRequired: openLoginRequired,
    onStopped: () => {
      stopped.value = true
      copyFallback.value = true
    },
  })
  const maintenance = useArtifactMaintenance({
    detail,
    disabled: uploadDisabled,
    saving,
    authLost,
    csrfExpired,
    cacheNow,
    beginRequest,
    adoptDetail: adoptArtifactDetail,
    onLoginRequired: openLoginRequired,
    onStopped: () => {
      stopped.value = true
      copyFallback.value = true
    },
  })
  const program = useDraftProgram({
    detail,
    disabled: uploadDisabled,
    saving,
    authLost,
    csrfExpired,
    cacheNow,
    beginRequest,
    adoptDetail: adoptArtifactDetail,
    onLoginRequired: openLoginRequired,
    onStopped: () => {
      stopped.value = true
      copyFallback.value = true
    },
  })
  // 发布与下架只改题目状态，不改草稿内容：成功后把服务器返回的状态写回详情，
  // 编辑页据此切换到只读（已发布）或恢复可编辑（下架后）。
  const publication = useDraftPublication({
    detail,
    dirty,
    disabled: computed(() => frozen.value || stopped.value || authLost.value),
    csrfExpired,
    environmentId,
    beginRequest,
    adoptStatus: (status) => {
      const current = detail.value
      if (current && current.status !== status) detail.value = { ...current, status }
    },
    onLoginRequired: openLoginRequired,
  })
  const writing = computed(
    () =>
      saving.value ||
      uploads.uploading.value ||
      maintenance.maintaining.value ||
      program.uploading.value ||
      publication.busy.value !== null,
  )
  const hasUnsavedWork = computed(
    () =>
      !!(
        dirty.value ||
        conflict.value ||
        pending.value ||
        restore.value ||
        uploads.needsRefresh.value ||
        maintenance.needsRefresh.value ||
        program.needsRefresh.value
      ),
  )
  const shouldWarnBeforeUnload = computed(() => writing.value || hasUnsavedWork.value)

  const logoutState = computed<EditingLeaveState | null>(() => {
    if (!auth.identity) return null
    if (writing.value) return 'busy'
    return hasUnsavedWork.value ? 'unsaved' : 'saved'
  })

  function leaveConfirmation() {
    if (
      uploads.needsRefresh.value ||
      maintenance.needsRefresh.value ||
      program.needsRefresh.value
    ) {
      const lost = cacheFailure ? '修改也未能暂存到本标签页，离开会丢失当前输入。' : ''
      return `${dirty.value ? '修改尚未保存到服务器，' : ''}测试数据或校验程序尚未确认。${lost}离开后重新进入此题将读取服务器清单。确认离开？`
    }
    return cacheFailure
      ? '修改尚未保存到服务器，且未能暂存到本标签页。离开会丢失当前输入，建议先复制全部字段。确认离开？'
      : '修改、冲突或保存结果可能尚未确认。确认离开后再进入同一题目，将先读取服务器并检查本标签页暂存。'
  }

  watch(
    [
      () => JSON.stringify(form),
      () => auth.leaving,
      writing,
      pending,
      uploads.needsRefresh,
      maintenance.needsRefresh,
      () => (restore.value ? 'restore' : conflict.value ? 'conflict' : 'normal'),
    ],
    () => {
      if (auth.leaving) return
      if (restore.value) return
      if (cacheTimer === undefined) cacheTimer = window.setTimeout(cacheNow, 400)
    },
    { immediate: true },
  )
  watch(
    () => auth.identity?.userId,
    (userId, previous) => {
      if (previous && userId && userId !== previous) {
        clearDraftCaches(previous)
      }
      sequence++
      detail.value = null
      Object.assign(form, emptyForm())
      uploads.reset()
      maintenance.reset()
      program.reset()
      publication.reset()
      verifying.value = false
      saving.value = false
      loading.value = false
      stopped.value = true
      restore.value = null
      conflict.value = null
      pending.value = null
      incompatible.value = null
      window.clearTimeout(cacheTimer)
      cacheTimer = undefined
      cacheNotice.value = ''
      cacheFailure = ''
      authLost.value = !userId
      message.value = '当前登录身份已变化，请重新进入编辑页。'
    },
  )

  onScopeDispose(() => {
    window.clearTimeout(cacheTimer)
    sequence++
  })

  return {
    load,
    editor: {
      detail,
      form,
      loading,
      saving,
      stopped,
      dirty,
      frozen,
      status,
      message,
      errors,
      save,
      csrfExpired,
    },
    review: { conflict, confirmMerge, discardConflict },
    cache: {
      restore,
      incompatible,
      cacheNotice,
      copied,
      copyText,
      copyFallback,
      restoreDraft,
      discardRestore,
      discardIncompatible,
      copyAll,
    },
    recovery: {
      authLost,
      pending: computed(() => pending.value !== null),
      verifying,
      recheckPending,
      openLoginRequired,
      onValidationConflict,
    },
    artifacts: {
      disabled: uploadDisabled,
      uploading: uploads.uploading,
      needsRefresh: uploads.needsRefresh,
      message: uploads.message,
      registeredId: uploads.registeredId,
      register: uploads.register,
      recheck: uploads.recheck,
      maintaining: maintenance.maintaining,
      maintenanceMessage: maintenance.message,
      maintenancePending: maintenance.needsRefresh,
      replace: maintenance.replace,
      remove: maintenance.remove,
      reorder: maintenance.reorder,
      recheckMaintenance: maintenance.recheck,
    },
    program: {
      current: program.current,
      uploading: program.uploading,
      message: program.message,
      needsRefresh: program.needsRefresh,
      upload: program.upload,
      replace: program.replace,
      remove: program.remove,
      recheck: program.recheck,
    },
    publication,
    navigation: {
      cacheNow,
      writing,
      hasUnsavedWork,
      shouldWarnBeforeUnload,
      leaveConfirmation,
      logoutState,
    },
  }
}
