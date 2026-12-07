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
  detailRevision: number | null
  restoredRevision: number | null
}

// Status text has a display priority. The control rules use the independent signals below.
export type DraftViewState =
  | { kind: 'loading' }
  | { kind: 'saved' }
  | { kind: 'dirty'; cached: boolean; cacheBlocked: boolean }
  | { kind: 'saving' }
  | { kind: 'uploading' }
  | { kind: 'pending' }
  | { kind: 'auth-lost' }
  | { kind: 'conflict' }
  | { kind: 'restoring' }
  | { kind: 'stopped' }
  | { kind: 'incompatible' }

// The order below is the precedence the view already used: later flags only decide the
// status text when no earlier flag is set, so saving stays visible while a conflict waits.
export function toDraftViewState(signals: DraftSignals): DraftViewState {
  if (signals.saving) return { kind: 'saving' }
  if (signals.uploading) return { kind: 'uploading' }
  if (signals.pending) return { kind: 'pending' }
  if (signals.authLost) return { kind: 'auth-lost' }
  if (signals.conflict) return { kind: 'conflict' }
  if (signals.restore) return { kind: 'restoring' }
  if (signals.stopped) return { kind: 'stopped' }
  if (signals.dirty)
    return { kind: 'dirty', cached: signals.cached, cacheBlocked: signals.cacheBlocked }
  if (signals.saved) return { kind: 'saved' }
  if (signals.incompatible) return { kind: 'incompatible' }
  return { kind: 'loading' }
}

export function statusText(state: DraftViewState): string {
  switch (state.kind) {
    case 'saving':
      return '正在保存到服务器…'
    case 'uploading':
      return '正在读取或上传测试数据…'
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

export function isFrozen(signals: DraftSignals): boolean {
  return (
    signals.saving ||
    signals.uploading ||
    signals.pending ||
    signals.uploadPending ||
    signals.authLost ||
    signals.restore
  )
}

export function canUpload(signals: DraftSignals): boolean {
  return (
    signals.detailRevision !== null &&
    !isFrozen(signals) &&
    !signals.stopped &&
    !signals.conflict &&
    (signals.restoredRevision === null || signals.restoredRevision === signals.detailRevision)
  )
}
