import { describe, expect, it, vi } from 'vitest'
import { InvalidPayloadError } from './http'
import { createProblem } from './problems'
import {
  isCreateProblemResult,
  isDeleteProblemResult,
  isProblemDetail,
  isProblemPage,
  isUploadReceipt,
} from './problem-payload'
import type { DraftProgramView, ProblemDetail } from '@/types/api'

function program(overrides: Partial<DraftProgramView> = {}): DraftProgramView {
  return {
    language: 'JAVA_21',
    contentDigest: 'b'.repeat(64),
    byteSize: 64,
    fileName: 'Validation.java',
    updatedAt: '2026-12-09T10:00:00Z',
    ...overrides,
  }
}

function detail(overrides: Partial<ProblemDetail> = {}): ProblemDetail {
  return {
    id: 'problem-1',
    draftId: 'draft-1',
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
    tags: null,
    timeLimitCpuMs: null,
    timeLimitWallMs: null,
    memoryLimitMiB: null,
    artifacts: [],
    programs: [],
    ...overrides,
  }
}

describe('problem detail payload', () => {
  it('accepts a complete draft detail', () => {
    expect(isProblemDetail(detail())).toBe(true)
  })

  it.each([null, undefined, 'ok', {}])('rejects an invalid response: %j', (value) => {
    expect(isProblemDetail(value)).toBe(false)
  })

  it.each([
    { revision: 1.5 },
    { revision: -1 },
    { id: 7 },
    { artifacts: 'none' },
    { tags: [1] },
    { memoryLimitMiB: '64' },
    { programs: 'none' },
    { programs: [{ language: 'JAVA_8' }] },
    { programs: [program({ contentDigest: 'not-a-digest' })] },
  ])('rejects a malformed draft detail: %j', (overrides) => {
    expect(isProblemDetail({ ...detail(), ...overrides })).toBe(false)
  })

  it('accepts the program metadata the backend now returns', () => {
    expect(isProblemDetail(detail({ programs: [program()] }))).toBe(true)
  })

  it('accepts a published problem without treating it as deleted', () => {
    expect(isProblemDetail(detail({ status: 'PUBLISHED', everPublished: true }))).toBe(true)
  })
})

describe('problem write and list payloads', () => {
  const created = { id: '100', draftId: '200', problemNo: 1, revision: 4 }

  it('validates a creation receipt', () => {
    expect(isCreateProblemResult(created)).toBe(true)
    expect(isCreateProblemResult({ ...created, revision: '4' })).toBe(false)
  })

  it('rejects a malformed success receipt from the creation endpoint', async () => {
    const fetcher = vi.fn().mockResolvedValue(
      Response.json({
        code: 0,
        data: { ...created, revision: '4' },
        message: '',
        requestId: 'create-1',
      }),
    )
    vi.stubGlobal('fetch', fetcher)
    try {
      await expect(createProblem('两数之和', {})).rejects.toBeInstanceOf(InvalidPayloadError)
      expect(fetcher).toHaveBeenCalledTimes(1)
    } finally {
      vi.unstubAllGlobals()
    }
  })

  it('validates a logical-delete receipt', () => {
    expect(isDeleteProblemResult({ ...created, status: 'DELETED' })).toBe(true)
    expect(isDeleteProblemResult({ ...created, status: 'DRAFT' })).toBe(false)
  })

  it('validates a problem page without changing the case-list contract', () => {
    const page = {
      items: [
        {
          ...created,
          title: '两数之和',
          difficulty: 'EASY',
          status: 'DRAFT',
          createdAt: null,
          updatedAt: null,
        },
      ],
      total: 1,
      pageNum: 1,
      pageSize: 20,
    }
    expect(isProblemPage(page)).toBe(true)
    expect(isProblemPage({ ...page, items: [{ ...page.items[0], difficulty: 'HARDER' }] })).toBe(
      false,
    )
    expect(isProblemPage({ cases: [] })).toBe(false)
  })

  it('validates an upload receipt', () => {
    expect(
      isUploadReceipt({
        artifactId: '300',
        kind: 'SAMPLE_INPUT',
        caseOrder: 1,
        displayOrder: 0,
        byteSize: 10,
        contentDigest: 'a'.repeat(64),
      }),
    ).toBe(true)
  })
})
