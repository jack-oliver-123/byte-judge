export interface DraftSignals {
  saving: boolean
  uploading: boolean
  pending: boolean
  authLost: boolean
  conflict: boolean
  restore: boolean
  stopped: boolean
  dirty: boolean
  saved: boolean
  incompatible: boolean
  cached: boolean
  cacheBlocked: boolean
  uploadPending: boolean
  /** Optional so callers that only model draft saving keep the original projection. */
  maintaining?: boolean
  maintenancePending?: boolean
  /** 校验程序的上传/替换/删除与测试数据上传同等对待：运行中冻结编辑，未确认时禁止继续写。 */
  programUploading?: boolean
  programPending?: boolean
  detailRevision: number | null
  restoredRevision: number | null
}

// Control decisions and status text both read from this single projection. These revision
// fields are independent of the status branch: a restored draft may be saving or conflicting.
interface DraftControlData {
  uploadPending: boolean
  maintenancePending: boolean
  programPending: boolean
  detailRevision: number | null
  restoredRevision: number | null
}

// Status text has a display priority. The control rules use the independent data on each variant.
export type DraftViewState = (
  | { kind: 'loading' }
  | { kind: 'saved' }
  | { kind: 'dirty'; cached: boolean; cacheBlocked: boolean }
  | { kind: 'saving' }
  | { kind: 'uploading' }
  | { kind: 'maintaining' }
  | { kind: 'program' }
  | { kind: 'pending' }
  | { kind: 'auth-lost' }
  | { kind: 'conflict'; restorePending: boolean }
  | { kind: 'restoring' }
  | { kind: 'stopped' }
  | { kind: 'incompatible' }
) &
  DraftControlData

// The order below is the precedence the view already used: later flags only decide the
// status text when no earlier flag is set, so saving stays visible while a conflict waits.
export function toDraftViewState(signals: DraftSignals): DraftViewState {
  const control: DraftControlData = {
    uploadPending: signals.uploadPending,
    maintenancePending: !!signals.maintenancePending,
    programPending: !!signals.programPending,
    detailRevision: signals.detailRevision,
    restoredRevision: signals.restoredRevision,
  }
  if (signals.saving) return { kind: 'saving', ...control }
  if (signals.uploading) return { kind: 'uploading', ...control }
  if (signals.maintaining) return { kind: 'maintaining', ...control }
  if (signals.programUploading) return { kind: 'program', ...control }
  if (signals.pending) return { kind: 'pending', ...control }
  if (signals.authLost) return { kind: 'auth-lost', ...control }
  if (signals.conflict) return { kind: 'conflict', restorePending: signals.restore, ...control }
  if (signals.restore) return { kind: 'restoring', ...control }
  if (signals.stopped) return { kind: 'stopped', ...control }
  if (signals.dirty)
    return {
      kind: 'dirty',
      cached: signals.cached,
      cacheBlocked: signals.cacheBlocked,
      ...control,
    }
  if (signals.saved) return { kind: 'saved', ...control }
  if (signals.incompatible) return { kind: 'incompatible', ...control }
  return { kind: 'loading', ...control }
}

export function statusText(state: DraftViewState): string {
  switch (state.kind) {
    case 'saving':
      return '正在保存到服务器…'
    case 'uploading':
      return '正在读取或上传测试数据…'
    case 'maintaining':
      return '正在维护测试数据…'
    case 'program':
      return '正在上传校验程序…'
    case 'pending':
      return '保存结果待确认，正在等待先读取服务器内容'
    case 'auth-lost':
      return '登录已失效，输入已尽量暂存，请重新登录后回来恢复'
    case 'conflict':
      return '修订冲突待处理，尚未写入服务器'
    case 'restoring':
      return '发现本标签页暂存，等待你确认是否恢复'
    case 'stopped':
      return '保存已停止，请保留输入'
    case 'dirty':
      if (state.cacheBlocked) return '有尚未保存到服务器的修改，但未能暂存到本标签页'
      if (state.cached) return '有尚未保存到服务器的修改（已暂存到本标签页）'
      return '有尚未保存到服务器的修改'
    case 'saved':
      return '已保存到服务器'
    // The page renders separate notices for the initial read and incompatible caches.
    case 'incompatible':
    case 'loading':
      return '已读取服务器草稿'
  }
}

export function isFrozen(state: DraftViewState): boolean {
  return (
    state.uploadPending ||
    state.maintenancePending ||
    state.programPending ||
    state.kind === 'saving' ||
    state.kind === 'uploading' ||
    state.kind === 'maintaining' ||
    state.kind === 'program' ||
    state.kind === 'pending' ||
    state.kind === 'auth-lost' ||
    state.kind === 'restoring' ||
    (state.kind === 'conflict' && state.restorePending)
  )
}

export function canUpload(state: DraftViewState): boolean {
  return (
    state.detailRevision !== null &&
    !isFrozen(state) &&
    state.kind !== 'stopped' &&
    !state.maintenancePending &&
    !state.programPending &&
    state.kind !== 'conflict' &&
    (state.restoredRevision === null || state.restoredRevision === state.detailRevision)
  )
}
