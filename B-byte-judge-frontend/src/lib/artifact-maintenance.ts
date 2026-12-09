import type {
  ArtifactChangeReceipt,
  ArtifactDeletionReceipt,
  ArtifactManifest,
  ArtifactOrderItem,
  ArtifactReorderReceipt,
  ProblemDetail,
} from '@/types/api'

export const MAX_ARTIFACT_BYTES = 1024 * 1024
export const MIN_DISPLAY_ORDER = 0
export const MAX_DISPLAY_ORDER = 10000

export type ArtifactOperation = 'replace' | 'delete' | 'reorder'

export interface OrderDraft {
  artifactId: string
  displayOrder: string | number
}

/** A selected file may be empty, but a missing file is not a replacement. */
export function replacementFileError(file: File | null | undefined): string {
  if (!file || typeof file.size !== 'number') return '请选择要替换的文件。'
  if (file.size > MAX_ARTIFACT_BYTES) return '单个文件不得超过 1 MiB。'
  return ''
}

export function parseDisplayOrder(value: string | number | null | undefined): number | null {
  if (typeof value === 'number')
    return Number.isSafeInteger(value) && value >= MIN_DISPLAY_ORDER && value <= MAX_DISPLAY_ORDER
      ? value
      : null
  if (typeof value !== 'string' || !/^\d+$/.test(value.trim())) return null
  const order = Number(value.trim())
  return Number.isSafeInteger(order) && order <= MAX_DISPLAY_ORDER ? order : null
}

/**
 * Validates the whole batch before a write. Identifiers come from the existing manifest, so a
 * replacement or deletion can never change a slot's kind or case order through this path.
 */
export function buildOrderChanges(
  current: readonly ArtifactManifest[],
  drafts: readonly OrderDraft[],
): { items: ArtifactOrderItem[]; error: string } {
  const known = new Map(current.map((artifact) => [artifact.artifactId, artifact]))
  const seen = new Set<string>()
  const items: ArtifactOrderItem[] = []
  for (const draft of drafts) {
    if (seen.has(draft.artifactId))
      return { items: [], error: '同一测试数据不能重复设置展示顺序。' }
    seen.add(draft.artifactId)
    const original = known.get(draft.artifactId)
    if (!original) return { items: [], error: '测试数据清单已变化，请重新读取清单后再调整顺序。' }
    const order = parseDisplayOrder(draft.displayOrder)
    if (order === null)
      return {
        items: [],
        error: `展示顺序须为 ${MIN_DISPLAY_ORDER}–${MAX_DISPLAY_ORDER} 的整数。`,
      }
    if (order !== original.displayOrder)
      items.push({ artifactId: draft.artifactId, displayOrder: order })
  }
  return { items, error: '' }
}

export function changeReceiptMatches(
  receipt: ArtifactChangeReceipt,
  previous: ProblemDetail,
  expected: string,
): boolean {
  const original = previous.artifacts.find((artifact) => artifact.artifactId === expected)
  return (
    !!original &&
    receipt.artifactId === expected &&
    receipt.kind === original.kind &&
    receipt.caseOrder === original.caseOrder &&
    receipt.displayOrder === original.displayOrder &&
    receipt.revision === previous.revision + 1
  )
}

export function deletionReceiptMatches(
  receipt: ArtifactDeletionReceipt,
  previous: ProblemDetail,
  expected: string,
): boolean {
  return (
    previous.artifacts.some((artifact) => artifact.artifactId === expected) &&
    receipt.artifactId === expected &&
    receipt.revision === previous.revision + 1
  )
}

export function reorderReceiptMatches(
  receipt: ArtifactReorderReceipt,
  previous: ProblemDetail,
  items: readonly ArtifactOrderItem[],
): boolean {
  if (items.length === 0) return false
  if (receipt.revision !== previous.revision + 1) return false
  if (receipt.artifacts.length !== previous.artifacts.length) return false
  const ids = new Set(receipt.artifacts.map((artifact) => artifact.artifactId))
  if (ids.size !== receipt.artifacts.length) return false
  const previousIds = new Set(previous.artifacts.map((artifact) => artifact.artifactId))
  if (ids.size !== previousIds.size || [...ids].some((id) => !previousIds.has(id))) return false
  return items.every((item) =>
    receipt.artifacts.some(
      (artifact) =>
        artifact.artifactId === item.artifactId && artifact.displayOrder === item.displayOrder,
    ),
  )
}

/** Compares only manifest metadata: storage paths and file bytes never cross the API. */
export function artifactListSignature(artifacts: readonly ArtifactManifest[]): string {
  return JSON.stringify(
    artifacts.map((artifact) => [
      artifact.artifactId,
      artifact.contentDigest,
      artifact.byteSize,
      artifact.fileName,
      artifact.kind,
      artifact.caseOrder,
      artifact.displayOrder,
    ]),
  )
}

/** Independently of the write response, decide what the authoritative GET actually showed. */
export function assessReadback(
  operation: ArtifactOperation,
  receipt: ArtifactChangeReceipt | ArtifactDeletionReceipt | ArtifactReorderReceipt | null,
  expected: { artifactId?: string; items?: readonly ArtifactOrderItem[] },
  previous: ProblemDetail,
  result: ProblemDetail,
): 'confirmed' | 'not-applied' | 'changed' {
  const before = artifactListSignature(previous.artifacts)
  const after = artifactListSignature(result.artifacts)
  if (!receipt) return before === after ? 'not-applied' : 'changed'
  if (operation === 'replace' && 'contentDigest' in receipt) {
    const artifact = result.artifacts.find(({ artifactId }) => artifactId === expected.artifactId)
    if (!artifact) return 'changed'
    return artifact.artifactId === receipt.artifactId &&
      receipt.contentDigest === artifact.contentDigest &&
      receipt.byteSize === artifact.byteSize &&
      receipt.fileName === artifact.fileName &&
      receipt.kind === artifact.kind &&
      receipt.caseOrder === artifact.caseOrder &&
      receipt.displayOrder === artifact.displayOrder
      ? 'confirmed'
      : 'changed'
  }
  if (operation === 'delete' && expected.artifactId !== undefined) {
    const removed = !result.artifacts.some(({ artifactId }) => artifactId === expected.artifactId)
    return removed && before !== after ? 'confirmed' : removed ? 'not-applied' : 'changed'
  }
  if (operation === 'reorder' && 'artifacts' in receipt) {
    const expectedItems = expected.items ?? []
    const ordersMatch = expectedItems.every((item) =>
      result.artifacts.some(
        (artifact) =>
          artifact.artifactId === item.artifactId && artifact.displayOrder === item.displayOrder,
      ),
    )
    return ordersMatch && artifactListSignature(receipt.artifacts) === after
      ? 'confirmed'
      : 'changed'
  }
  return 'changed'
}
