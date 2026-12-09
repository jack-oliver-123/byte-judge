import { describe, expect, it } from 'vitest'
import type { ArtifactManifest, ProblemDetail } from '@/types/api'
import {
  MAX_ARTIFACT_BYTES,
  assessReadback,
  buildOrderChanges,
  changeReceiptMatches,
  deletionReceiptMatches,
  parseDisplayOrder,
  reorderReceiptMatches,
  replacementFileError,
} from './artifact-maintenance'

const artifact: ArtifactManifest = {
  artifactId: '300',
  kind: 'SAMPLE_INPUT',
  caseOrder: 1,
  displayOrder: 2,
  fileName: 'sample.in',
  byteSize: 3,
  contentDigest: 'a'.repeat(64),
}
const second: ArtifactManifest = { ...artifact, artifactId: '301', displayOrder: 5 }
const detail: ProblemDetail = {
  id: '100',
  draftId: '200',
  problemNo: 1,
  title: '两数之和',
  difficulty: null,
  status: 'DRAFT',
  revision: 4,
  createdAt: null,
  updatedAt: null,
  everPublished: false,
  statement: null,
  inputDescription: null,
  outputDescription: null,
  tags: [],
  timeLimitCpuMs: null,
  timeLimitWallMs: null,
  memoryLimitMiB: null,
  artifacts: [artifact, second],
  programs: [],
}

function fileWithSize(size: number): File {
  return new File([new Uint8Array(size)], 'sample.in')
}

describe('replacement file rules', () => {
  it('accepts an empty file and the exact size limit', () => {
    expect(replacementFileError(fileWithSize(0))).toBe('')
    expect(replacementFileError(fileWithSize(MAX_ARTIFACT_BYTES))).toBe('')
  })

  it('rejects a missing file and anything over 1 MiB', () => {
    expect(replacementFileError(null)).toContain('请选择')
    expect(replacementFileError(fileWithSize(MAX_ARTIFACT_BYTES + 1))).toContain('1 MiB')
  })
})

describe('display order input', () => {
  it.each([
    ['0', 0],
    [' 10000 ', 10000],
    [7, 7],
  ])('accepts %j', (input, expected) => {
    expect(parseDisplayOrder(input)).toBe(expected)
  })

  it.each(['', '  ', '-1', '1.5', '10001', 'abc', NaN, 10001, null, undefined])(
    'rejects %j',
    (input) => {
      expect(parseDisplayOrder(input)).toBeNull()
    },
  )
})

describe('batch order validation', () => {
  const drafts = (values: Record<string, string | number>) =>
    Object.entries(values).map(([artifactId, displayOrder]) => ({ artifactId, displayOrder }))

  it('keeps only orders that actually changed', () => {
    expect(buildOrderChanges(detail.artifacts, drafts({ '300': '2', '301': '7' }))).toEqual({
      items: [{ artifactId: '301', displayOrder: 7 }],
      error: '',
    })
  })

  it('refuses an empty batch, duplicate ids, unknown slots and bad orders', () => {
    expect(buildOrderChanges(detail.artifacts, [])).toEqual({ items: [], error: '' })
    expect(
      buildOrderChanges(detail.artifacts, [
        { artifactId: '300', displayOrder: 3 },
        { artifactId: '300', displayOrder: 4 },
      ]).error,
    ).toContain('重复')
    expect(buildOrderChanges(detail.artifacts, drafts({ '999': '1' })).error).toContain(
      '清单已变化',
    )
    expect(buildOrderChanges(detail.artifacts, drafts({ '300': '10001' })).error).toContain(
      '0–10000',
    )
  })
})

describe('receipt semantics', () => {
  const changed = {
    ...artifact,
    contentDigest: 'b'.repeat(64),
    revision: 5,
  }

  it('checks that a replacement keeps the whole slot identity', () => {
    expect(changeReceiptMatches(changed, detail, '300')).toBe(true)
    expect(changeReceiptMatches({ ...changed, revision: 4 }, detail, '300')).toBe(false)
    expect(changeReceiptMatches({ ...changed, kind: 'HIDDEN_INPUT' }, detail, '300')).toBe(false)
    expect(changeReceiptMatches({ ...changed, caseOrder: 2 }, detail, '300')).toBe(false)
    expect(changeReceiptMatches({ ...changed, displayOrder: 3 }, detail, '300')).toBe(false)
    expect(changeReceiptMatches(changed, detail, '999')).toBe(false)
  })

  it('checks that a deletion names a live slot and the next revision', () => {
    expect(deletionReceiptMatches({ artifactId: '300', revision: 5 }, detail, '300')).toBe(true)
    expect(deletionReceiptMatches({ artifactId: '999', revision: 5 }, detail, '999')).toBe(false)
    expect(deletionReceiptMatches({ artifactId: '300', revision: 6 }, detail, '300')).toBe(false)
  })

  it('checks the complete reorder manifest list and every requested order', () => {
    const receipt = {
      artifacts: [
        { ...second, displayOrder: 2 },
        { ...artifact, displayOrder: 5 },
      ],
      revision: 5,
    }
    expect(
      reorderReceiptMatches(receipt, detail, [
        { artifactId: '301', displayOrder: 2 },
        { artifactId: '300', displayOrder: 5 },
      ]),
    ).toBe(true)
    expect(reorderReceiptMatches(receipt, detail, [{ artifactId: '301', displayOrder: 2 }])).toBe(
      true,
    )
    expect(reorderReceiptMatches(receipt, detail, [{ artifactId: '301', displayOrder: 9 }])).toBe(
      false,
    )
    expect(
      reorderReceiptMatches({ ...receipt, artifacts: [receipt.artifacts[0]!] }, detail, []),
    ).toBe(false)
    expect(
      reorderReceiptMatches(
        { ...receipt, artifacts: [receipt.artifacts[0]!, receipt.artifacts[0]!] },
        detail,
        [{ artifactId: '301', displayOrder: 2 }],
      ),
    ).toBe(false)
  })
})

describe('readback assessment', () => {
  it('confirms a replacement only when the manifest matches the receipt', () => {
    const receipt = { ...artifact, contentDigest: 'b'.repeat(64), revision: 5 }
    const result = { ...detail, revision: 5, artifacts: [receipt, second] }
    expect(assessReadback('replace', receipt, { artifactId: '300' }, detail, result)).toBe(
      'confirmed',
    )
    expect(
      assessReadback('replace', receipt, { artifactId: '300' }, detail, {
        ...result,
        artifacts: [{ ...receipt, byteSize: 4 }, second],
      }),
    ).toBe('changed')
  })

  it('confirms a deletion only when the slot disappears', () => {
    const receipt = { artifactId: '300', revision: 5 }
    expect(
      assessReadback('delete', receipt, { artifactId: '300' }, detail, {
        ...detail,
        revision: 5,
        artifacts: [second],
      }),
    ).toBe('confirmed')
    expect(
      assessReadback('delete', receipt, { artifactId: '300' }, detail, {
        ...detail,
        revision: 5,
      }),
    ).toBe('changed')
  })

  it('treats a lost response as not applied when the manifest did not move', () => {
    expect(assessReadback('replace', null, { artifactId: '300' }, detail, detail)).toBe(
      'not-applied',
    )
    expect(
      assessReadback('replace', null, { artifactId: '300' }, detail, {
        ...detail,
        revision: 5,
        artifacts: [{ ...artifact, displayOrder: 9 }, second],
      }),
    ).toBe('changed')
  })
})
