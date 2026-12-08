import { afterEach, describe, expect, it, vi } from 'vitest'
import { ApiError, writeFailure } from './http'
import { getLatestValidation, getValidationCases, startValidation } from './validation'

function respond(data: unknown) {
  const fetcher = vi
    .fn()
    .mockResolvedValue(Response.json({ code: 0, data, message: '', requestId: 'validation-1' }))
  vi.stubGlobal('fetch', fetcher)
  return fetcher
}

const runningRound = {
  roundId: '400',
  status: 'RUNNING',
  draftRevision: 4,
  contentDigest: 'b'.repeat(64),
}

afterEach(() => vi.unstubAllGlobals())

describe('validation endpoint payloads', () => {
  it('accepts a start response with the four documented fields', async () => {
    respond(runningRound)
    await expect(
      startValidation(
        '100',
        {
          language: 'JAVA_21',
          environmentId: 'java21-local',
          expectedRevision: 4,
        },
        {},
      ),
    ).resolves.toEqual(runningRound)
  })

  it('reports a malformed start response as an unknown write and keeps the request ID', async () => {
    const fetcher = respond({ ...runningRound, draftRevision: '4' })
    const error: unknown = await startValidation(
      '100',
      {
        language: 'JAVA_21',
        environmentId: 'java21-local',
        expectedRevision: 4,
      },
      {},
    ).catch((error: unknown) => error)

    expect(error).toBeInstanceOf(ApiError)
    expect(error).toMatchObject({ status: 200, requestId: 'validation-1' })
    expect(writeFailure(error).kind).toBe('unknown')
    expect(fetcher).toHaveBeenCalledTimes(1)
  })

  it('distinguishes the absence of a round from a malformed latest status', async () => {
    respond({ status: 'UNVERIFIED' })
    await expect(getLatestValidation('100')).resolves.toMatchObject({ status: 'UNVERIFIED' })
    respond({ status: 'PASSED', roundId: null })
    await expect(getLatestValidation('100')).rejects.toBeInstanceOf(ApiError)
  })

  it('distinguishes an empty case list from a malformed case list', async () => {
    respond({ cases: [] })
    await expect(getValidationCases('100', '400')).resolves.toEqual([])
    respond({ cases: [null] })
    await expect(getValidationCases('100', '400')).rejects.toBeInstanceOf(ApiError)
  })
})
