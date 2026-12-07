import { describe, expect, it } from 'vitest'
import {
  canUpload,
  isFrozen,
  statusText,
  toDraftViewState,
  type DraftSignals,
  type DraftViewState,
} from '@/lib/draft-state'
function signalsFor(overrides: Partial<DraftSignals> = {}): DraftSignals {
  return {
    saving: false,
    uploading: false,
    pending: false,
    authLost: false,
    conflict: false,
    restore: false,
    stopped: false,
    dirty: false,
    saved: false,
    incompatible: false,
    cached: false,
    cacheBlocked: false,
    uploadPending: false,
    detailRevision: 3,
    restoredRevision: null,
    ...overrides,
  }
}
describe('draft status and controls', () => {
  const cases: [Partial<DraftSignals>, DraftViewState['kind'], string, boolean, boolean][] = [
    [{ saving: true }, 'saving', '正在保存到服务器…', true, false],
    [{ uploading: true }, 'uploading', '正在读取或上传测试数据…', true, false],
    [{ pending: true }, 'pending', '保存结果待确认，正在等待先读取服务器内容', true, false],
    [
      { authLost: true },
      'auth-lost',
      '登录已失效，输入已尽量暂存，请重新登录后回来恢复',
      true,
      false,
    ],
    [{ conflict: true }, 'conflict', '修订冲突待处理，尚未写入服务器', false, false],
    [{ restore: true }, 'restoring', '发现本标签页暂存，等待你确认是否恢复', true, false],
    [{ stopped: true }, 'stopped', '保存已停止，请保留输入', false, false],
    [{ dirty: true }, 'dirty', '有尚未保存到服务器的修改', false, true],
    [
      { dirty: true, cached: true },
      'dirty',
      '有尚未保存到服务器的修改（已暂存到本标签页）',
      false,
      true,
    ],
    [
      { dirty: true, cacheBlocked: true, cached: true },
      'dirty',
      '有尚未保存到服务器的修改，但未能暂存到本标签页',
      false,
      true,
    ],
    [{ saved: true }, 'saved', '已保存到服务器', false, true],
    [{ incompatible: true }, 'incompatible', '已读取服务器草稿', false, true],
    [{}, 'loading', '已读取服务器草稿', false, true],
  ]
  it.each(cases)('%j yields %s with %s', (overrides, kind, text, frozen, uploadAllowed) => {
    const signals = signalsFor(overrides)
    const state = toDraftViewState(signals)
    expect(state.kind).toBe(kind)
    expect(statusText(state)).toBe(text)
    expect(isFrozen(signals)).toBe(frozen)
    expect(canUpload(signals)).toBe(uploadAllowed)
  })
})
describe('draft status precedence', () => {
  const cases: [Partial<DraftSignals>, DraftViewState['kind']][] = [
    [{ saving: true, uploading: true }, 'saving'],
    [{ uploading: true, pending: true }, 'uploading'],
    [{ pending: true, authLost: true }, 'pending'],
    [{ authLost: true, conflict: true }, 'auth-lost'],
    [{ conflict: true, restore: true }, 'conflict'],
    [{ restore: true, stopped: true }, 'restoring'],
    [{ stopped: true, dirty: true }, 'stopped'],
    [{ dirty: true, saved: true }, 'dirty'],
    [{ saved: true, incompatible: true }, 'saved'],
  ]
  it.each(cases)('%j yields %s', (overrides, kind) => {
    expect(toDraftViewState(signalsFor(overrides)).kind).toBe(kind)
  })
  it('renders the saving text while a conflict waits', () => {
    expect(statusText(toDraftViewState(signalsFor({ saving: true, conflict: true })))).toBe(
      '正在保存到服务器…',
    )
  })
})
describe('control restrictions with overlapping signals', () => {
  const cases: [Partial<DraftSignals>, boolean, boolean][] = [
    [{ conflict: true, restore: true }, true, false],
    [{ stopped: true, dirty: true }, false, false],
    [{ uploadPending: true, dirty: true }, true, false],
    [{ detailRevision: null }, false, false],
    [{ restoredRevision: 2, dirty: true }, false, false],
    [{ restoredRevision: 3, dirty: true }, false, true],
    [{ detailRevision: 0, restoredRevision: 0 }, false, true],
  ]
  it.each(cases)('%j gives frozen=%s and canUpload=%s', (overrides, frozen, uploadAllowed) => {
    const signals = signalsFor(overrides)
    expect(isFrozen(signals)).toBe(frozen)
    expect(canUpload(signals)).toBe(uploadAllowed)
  })
})
