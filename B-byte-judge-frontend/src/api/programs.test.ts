import { afterEach, describe, expect, it, vi } from 'vitest'
import { ApiError, InvalidPayloadError, writeFailure } from './http'
import { deleteProgram, replaceProgram, uploadProgram } from './programs'
import { MAX_PROGRAM_BYTES, isProgramReceipt, isProgramView, programFileError } from './program-payload'

const receipt = {
  language: 'JAVA_21',
  contentDigest: 'b'.repeat(64),
  byteSize: 64,
  fileName: 'Validation.java',
  revision: 5,
}

function respond(data: unknown, requestId = 'program-1') {
  const fetcher = vi
    .fn()
    .mockResolvedValue(Response.json({ code: 0, data, message: '', requestId }))
  vi.stubGlobal('fetch', fetcher)
  return fetcher
}

function file(name = 'Validation.java', content = 'class Validation {}\n'): File {
  return new File([content], name, { type: 'text/plain' })
}

afterEach(() => vi.unstubAllGlobals())

describe('validation program receipts', () => {
  it('accepts the documented receipt shape', () => {
    expect(isProgramReceipt(receipt)).toBe(true)
  })

  it.each([
    { language: 'JAVA_8' },
    { contentDigest: 'not-a-digest' },
    { contentDigest: 'B'.repeat(64) },
    { byteSize: 0 },
    { byteSize: MAX_PROGRAM_BYTES + 1 },
    { byteSize: 1.5 },
    { fileName: '' },
    { revision: '5' },
    { revision: -1 },
    { updatedAt: '2026-12-09T10:00:00Z' },
    { programId: '31' },
  ])('rejects a malformed receipt: %j', (overrides) => {
    expect(isProgramReceipt({ ...receipt, ...overrides })).toBe(false)
  })

  it('keeps the draft view separate from the receipt', () => {
    expect(isProgramView({ ...receipt, updatedAt: null })).toBe(false)
    expect(isProgramView({ ...receipt, updatedAt: null, revision: undefined })).toBe(false)
  })
})

describe('validation program endpoints', () => {
  it('uploads with the language and revision in the query and only the file in the body', async () => {
    const fetcher = respond(receipt)
    const target = file()

    await expect(uploadProgram('100', target, 4, { 'X-CSRF-TOKEN': 'token' })).resolves.toEqual(
      receipt,
    )

    const [url, init] = fetcher.mock.calls[0] as [string, RequestInit]
    expect(url).toBe('/api/v1/admin/problems/100/draft/program?language=JAVA_21&expectedRevision=4')
    expect(init.method).toBe('POST')
    expect(init.body).toBeInstanceOf(FormData)
    const body = init.body as FormData
    expect(Array.from(body.keys())).toEqual(['file'])
    expect((body.get('file') as File).name).toBe('Validation.java')
    expect(init.headers).toMatchObject({ 'X-CSRF-TOKEN': 'token' })
  })

  it('replaces with PUT on the same slot', async () => {
    const fetcher = respond({ ...receipt, revision: 6 })

    await expect(replaceProgram('100', file(), 5, {})).resolves.toMatchObject({ revision: 6 })

    const [url, init] = fetcher.mock.calls[0] as [string, RequestInit]
    expect(url).toBe('/api/v1/admin/problems/100/draft/program?language=JAVA_21&expectedRevision=5')
    expect(init.method).toBe('PUT')
  })

  it('deletes with DELETE and no body', async () => {
    const fetcher = respond({ ...receipt, revision: 7 })

    await expect(deleteProgram('100', 6, {})).resolves.toMatchObject({ revision: 7 })

    const [url, init] = fetcher.mock.calls[0] as [string, RequestInit]
    expect(url).toBe('/api/v1/admin/problems/100/draft/program?language=JAVA_21&expectedRevision=6')
    expect(init.method).toBe('DELETE')
    expect(init.body).toBeUndefined()
  })

  it('reports a malformed success receipt as an invalid payload, not as success', async () => {
    respond({ ...receipt, byteSize: '64' })

    await expect(uploadProgram('100', file(), 4, {})).rejects.toBeInstanceOf(InvalidPayloadError)
  })

  it('keeps a server rejection distinguishable from an unknown outcome', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue(
        Response.json(
          { code: 40910, data: null, message: 'conflict', requestId: 'program-2' },
          { status: 409 },
        ),
      ),
    )
    const rejected: unknown = await uploadProgram('100', file(), 4, {}).catch(
      (error: unknown) => error,
    )
    expect(rejected).toBeInstanceOf(ApiError)
    expect(writeFailure(rejected).kind).toBe('rejected')

    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('network down')))
    const unknown: unknown = await uploadProgram('100', file(), 4, {}).catch(
      (error: unknown) => error,
    )
    expect(writeFailure(unknown).kind).toBe('unknown')
  })
})

describe('local program file checks', () => {
  it.each([
    [null, '请选择 Java 21 校验程序文件。'],
    [file('Empty.java', ''), '校验程序不能是空文件。'],
  ])('rejects a file before it is sent: %s', (target, message) => {
    expect(programFileError(target as File | null)).toBe(message)
  })

  it('rejects a program above the single-file bound', () => {
    const oversized = { size: MAX_PROGRAM_BYTES + 1 } as File
    expect(programFileError(oversized)).toBe('校验程序不得超过 1 MiB。')
    expect(programFileError(file())).toBe('')
  })
})
