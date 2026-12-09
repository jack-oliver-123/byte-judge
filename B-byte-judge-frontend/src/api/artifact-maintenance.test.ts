import { afterEach, describe, expect, it, vi } from 'vitest'
import type { ArtifactManifest } from '@/types/api'
import { InvalidPayloadError, writeFailure } from './http'
import { isDeleteReceipt, isReplaceReceipt, isReorderReceipt } from './problem-payload'
import { deleteArtifact, replaceArtifact, reorderArtifacts } from './problems'

const artifact: ArtifactManifest = {
  artifactId: '300',
  kind: 'SAMPLE_INPUT',
  caseOrder: 1,
  displayOrder: 2,
  fileName: 'sample.in',
  byteSize: 0,
  contentDigest: 'a'.repeat(64),
}
const change = { ...artifact, contentDigest: 'b'.repeat(64), revision: 5 }
const deletion = { artifactId: '300', revision: 5 }
const reorder = {
  artifacts: [
    { ...artifact, displayOrder: 7 },
    { ...artifact, artifactId: '301' },
  ],
  revision: 5,
}

function respond(data: unknown) {
  const fetcher = vi
    .fn()
    .mockResolvedValue(Response.json({ code: 0, data, message: '', requestId: 'artifact-1' }))
  vi.stubGlobal('fetch', fetcher)
  return fetcher
}

afterEach(() => vi.unstubAllGlobals())

describe('maintenance receipt envelopes', () => {
  it('accepts the three documented receipt shapes', () => {
    expect(isReplaceReceipt(change)).toBe(true)
    expect(isDeleteReceipt(deletion)).toBe(true)
    expect(isReorderReceipt(reorder)).toBe(true)
  })

  it('accepts Snowflake identifiers that exceed the JavaScript safe integer range', () => {
    const snowflake = '2130181773668126721'
    expect(isReplaceReceipt({ ...change, artifactId: snowflake })).toBe(true)
    expect(isDeleteReceipt({ ...deletion, artifactId: snowflake })).toBe(true)
    expect(
      isReorderReceipt({
        ...reorder,
        artifacts: reorder.artifacts.map((item) => ({ ...item, artifactId: snowflake })),
      }),
    ).toBe(false) // duplicate identifiers must still be rejected
    expect(
      isReorderReceipt({
        ...reorder,
        artifacts: reorder.artifacts.map((item, index) => ({
          ...item,
          artifactId: index === 0 ? snowflake : '2130181773668126722',
        })),
      }),
    ).toBe(true)
  })

  it.each([
    { artifactId: 300 },
    { artifactId: 'abc' },
    { artifactId: '0' },
    { contentDigest: 'A'.repeat(64) },
    { contentDigest: 'abc' },
    { byteSize: -1 },
    { fileName: 3 },
    { kind: 'UNKNOWN' },
    { caseOrder: 0 },
    { displayOrder: 10001 },
    { revision: -1 },
    { revision: 1.5 },
  ])('rejects a malformed replacement receipt: %j', (override) => {
    expect(isReplaceReceipt({ ...change, ...override })).toBe(false)
  })

  it('rejects a malformed deletion receipt', () => {
    expect(isDeleteReceipt({ ...deletion, revision: '5' })).toBe(false)
    expect(isDeleteReceipt({ ...deletion, artifactId: 'x' })).toBe(false)
    expect(isDeleteReceipt({ ...deletion, contentDigest: 'a'.repeat(64) })).toBe(false)
  })

  it('rejects malformed reorder manifests and revisions', () => {
    expect(isReorderReceipt({ ...reorder, artifacts: [] })).toBe(false)
    expect(isReorderReceipt({ ...reorder, artifacts: [null] })).toBe(false)
    expect(
      isReorderReceipt({ ...reorder, artifacts: [{ ...artifact, contentDigest: 'ABC' }] }),
    ).toBe(false)
    expect(
      isReorderReceipt({
        ...reorder,
        artifacts: [reorder.artifacts[0], reorder.artifacts[0]],
      }),
    ).toBe(false)
    expect(isReorderReceipt({ ...reorder, revision: -1 })).toBe(false)
    expect(isReorderReceipt({ ...reorder, artifacts: undefined })).toBe(false)
  })
})

describe('maintenance endpoints', () => {
  it('sends a replacement as multipart PUT with the current revision', async () => {
    const fetcher = respond(change)
    const file = new File([], 'sample.in')
    await expect(
      replaceArtifact('100', '300', file, 4, { 'X-CSRF-TOKEN': 'token' }),
    ).resolves.toEqual(change)
    const [path, options] = fetcher.mock.calls[0]!
    expect(path).toBe('/api/v1/admin/problems/100/draft/artifacts/300')
    expect(options?.method).toBe('PUT')
    expect(options?.headers).toEqual({ 'X-CSRF-TOKEN': 'token' })
    const body = options?.body as FormData
    expect(body.get('file')).toBe(file)
    expect(body.get('expectedRevision')).toBe('4')
  })

  it('sends a deletion with an expectedRevision query', async () => {
    const fetcher = respond(deletion)
    await expect(deleteArtifact('100', '300', 4, {})).resolves.toEqual(deletion)
    expect(fetcher.mock.calls[0]![0]).toBe(
      '/api/v1/admin/problems/100/draft/artifacts/300?expectedRevision=4',
    )
    expect(fetcher.mock.calls[0]![1]?.method).toBe('DELETE')
  })

  it('sends the ordered items as strict JSON', async () => {
    const fetcher = respond(reorder)
    const items = [{ artifactId: '301', displayOrder: 7 }]
    await expect(reorderArtifacts('100', items, 4, {})).resolves.toEqual(reorder)
    const [path, options] = fetcher.mock.calls[0]!
    expect(path).toBe('/api/v1/admin/problems/100/draft/artifacts')
    expect(options?.method).toBe('PATCH')
    expect(JSON.parse(options?.body as string)).toEqual({ expectedRevision: 4, items })
  })

  it('classifies a damaged receipt as an unknown write and keeps the request id', async () => {
    respond({ ...change, revision: '5' })
    const error: unknown = await replaceArtifact('100', '300', new File([], 'a.in'), 4, {}).catch(
      (error: unknown) => error,
    )
    expect(error).toBeInstanceOf(InvalidPayloadError)
    expect(error).toMatchObject({ status: 200, requestId: 'artifact-1' })
    expect(writeFailure(error).kind).toBe('unknown')
  })
})
