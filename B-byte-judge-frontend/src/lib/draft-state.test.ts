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

// The predicates as they were written against the source signals, kept only as an oracle.
function frozenFromSignals(signals: DraftSignals): boolean {
  return (
    signals.saving ||
    signals.uploading ||
    signals.pending ||
    signals.uploadPending ||
    signals.authLost ||
    signals.restore
  )
}

function uploadFromSignals(signals: DraftSignals): boolean {
  return (
    signals.detailRevision !== null &&
    !frozenFromSignals(signals) &&
    !signals.stopped &&
    !signals.conflict &&
    (signals.restoredRevision === null || signals.restoredRevision === signals.detailRevision)
  )
}

describe('draft status and controls', () => {
  const cases: [Partial<DraftSignals>, DraftViewState['kind'], string, boolean, boolean][] = [
    [{ saving: true }, 'saving', '正在保存到服务器…', true, false],
    [{ uploading: true }, 'uploading', '正在读取或上传测试数据…', true, false],
    [{ maintaining: true }, 'maintaining', '正在维护测试数据…', true, false],
    [{ programUploading: true }, 'program', '正在上传校验程序…', true, false],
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
    const state = toDraftViewState(signalsFor(overrides))
    expect(state.kind).toBe(kind)
    expect(statusText(state)).toBe(text)
    expect(isFrozen(state)).toBe(frozen)
    expect(canUpload(state)).toBe(uploadAllowed)
  })
})

describe('draft status precedence', () => {
  const cases: [Partial<DraftSignals>, DraftViewState['kind']][] = [
    [{ saving: true, uploading: true }, 'saving'],
    [{ uploading: true, maintaining: true }, 'uploading'],
    [{ maintaining: true, pending: true }, 'maintaining'],
    [{ programUploading: true, pending: true }, 'program'],
    [{ maintaining: true, programUploading: true }, 'maintaining'],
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
    [{ maintenancePending: true, dirty: true }, true, false],
    [{ programPending: true, dirty: true }, true, false],
    [{ detailRevision: null }, false, false],
    [{ restoredRevision: 2, dirty: true }, false, false],
    [{ restoredRevision: 3, dirty: true }, false, true],
    [{ detailRevision: 0, restoredRevision: 0 }, false, true],
  ]
  it.each(cases)('%j gives frozen=%s and canUpload=%s', (overrides, frozen, uploadAllowed) => {
    const state = toDraftViewState(signalsFor(overrides))
    expect(isFrozen(state)).toBe(frozen)
    expect(canUpload(state)).toBe(uploadAllowed)
  })

  it('projects all 73,728 signal combinations without disagreeing with the old predicates', () => {
    const booleanKeys = [
      'saving',
      'uploading',
      'pending',
      'authLost',
      'conflict',
      'restore',
      'stopped',
      'dirty',
      'saved',
      'incompatible',
      'cached',
      'cacheBlocked',
      'uploadPending',
    ] as const
    const revisions = [null, 3, 4] as const
    let combinations = 0
    for (let mask = 0; mask < 1 << booleanKeys.length; mask++) {
      for (const detailRevision of revisions) {
        for (const restoredRevision of revisions) {
          const overrides = Object.fromEntries(
            booleanKeys.map((key, index) => [key, Boolean(mask & (1 << index))]),
          ) as Partial<DraftSignals>
          const signals = signalsFor({ ...overrides, detailRevision, restoredRevision })
          const state = toDraftViewState(signals)
          expect(isFrozen(state)).toBe(frozenFromSignals(signals))
          expect(canUpload(state)).toBe(uploadFromSignals(signals))
          expect(isFrozen(state) && canUpload(state)).toBe(false)
          combinations++
        }
      }
    }
    expect(combinations).toBe(73_728)
  })
})
