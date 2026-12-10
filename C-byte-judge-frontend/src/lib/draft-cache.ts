// 当前标签页会话草稿（FR-05 / UX-03）：按 账户/游客、场景、题目版本、语言 隔离，
// 1 秒内自动暂存，切题与刷新恢复；主动退出清理本账户草稿，换账户不展示他人草稿。

export interface DraftScope {
  owner: string
  context: string
  problemId: string
  versionId: string
  language: string
}

export interface DraftRecord {
  source: string
  updatedAt: string
}

const PREFIX = 'bj-c-draft:'

function key(scope: DraftScope): string {
  return `${PREFIX}${scope.owner}:${scope.context}:${scope.problemId}:${scope.versionId}:${scope.language}`
}

function storage(): Storage | null {
  try {
    return window.sessionStorage
  } catch {
    return null
  }
}

export function saveDraft(scope: DraftScope, source: string, now: string): boolean {
  const store = storage()
  if (!store) return false
  try {
    store.setItem(key(scope), JSON.stringify({ source, updatedAt: now } satisfies DraftRecord))
    return true
  } catch {
    // 存储已满或被禁用；草稿只是体验优化，不能阻塞编辑与提交。
    return false
  }
}

export function loadDraft(scope: DraftScope): DraftRecord | null {
  const store = storage()
  if (!store) return null
  try {
    const raw = store.getItem(key(scope))
    if (!raw) return null
    const value: unknown = JSON.parse(raw)
    if (
      !!value &&
      typeof value === 'object' &&
      typeof (value as DraftRecord).source === 'string' &&
      typeof (value as DraftRecord).updatedAt === 'string'
    )
      return value as DraftRecord
  } catch {
    // 忽略损坏的草稿。
  }
  return null
}

export function clearDrafts(predicate: (scope: DraftScope) => boolean): void {
  const store = storage()
  if (!store) return
  const drop: string[] = []
  for (let i = 0; i < store.length; i++) {
    const name = store.key(i)
    if (!name?.startsWith(PREFIX)) continue
    const parts = name.slice(PREFIX.length).split(':')
    if (parts.length !== 5) continue
    const scope: DraftScope = {
      owner: parts[0] ?? '',
      context: parts[1] ?? '',
      problemId: parts[2] ?? '',
      versionId: parts[3] ?? '',
      language: parts[4] ?? '',
    }
    if (predicate(scope)) drop.push(name)
  }
  for (const name of drop) store.removeItem(name)
}
