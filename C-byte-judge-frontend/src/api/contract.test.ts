import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { changePassword, getProfile, updateProfile } from '@/api/auth'
import { clearCsrf } from '@/api/http'
import { runSolution, submitSolution } from '@/api/submissions'

function envelope<T>(data: T): Record<string, unknown> {
  return { code: 0, data, message: 'ok', requestId: 'r', serverTime: '2026-01-01T00:00:00Z' }
}

describe('request bodies match Charlie strict DTOs', () => {
  beforeEach(() => {
    clearCsrf()
    vi.stubGlobal('fetch', vi.fn())
  })
  afterEach(() => vi.unstubAllGlobals())

  function lastBody(): Record<string, unknown> {
    const calls = vi.mocked(fetch).mock.calls
    const init = calls[calls.length - 1]![1] as RequestInit
    return JSON.parse(String(init.body)) as Record<string, unknown>
  }

  it('GET /users/me/profile, POST /users/me/profile with only nickname+bio+phone', async () => {
    // GET needs no CSRF: first response is the profile.
    vi.mocked(fetch)
      .mockResolvedValueOnce(
        new Response(JSON.stringify(envelope({ nickname: null, bio: null, phone: null }))),
      )
      .mockResolvedValueOnce(new Response(JSON.stringify(envelope({ headerName: 'X-CSRF', token: 't' }))))
      .mockResolvedValueOnce(
        new Response(JSON.stringify(envelope({ nickname: '我', bio: null, phone: null }))),
      )

    await getProfile()
    expect(vi.mocked(fetch).mock.calls[0]![0]).toBe('/api/v1/users/me/profile')

    await updateProfile({ nickname: '我', bio: null, phone: null })
    expect(vi.mocked(fetch).mock.calls[2]![0]).toBe('/api/v1/users/me/profile')
    expect(lastBody()).toEqual({ nickname: '我', bio: null, phone: null })
  })

  it('POST /users/me/password with confirmation field, not confirmPassword', async () => {
    vi.mocked(fetch)
      .mockResolvedValueOnce(new Response(JSON.stringify(envelope({ headerName: 'X-CSRF', token: 't' }))))
      .mockResolvedValueOnce(new Response(JSON.stringify(envelope(null))))

    await changePassword({ oldPassword: 'old', newPassword: 'newpass', confirmation: 'newpass' })
    expect(vi.mocked(fetch).mock.calls[1]![0]).toBe('/api/v1/users/me/password')
    expect(lastBody()).toEqual({ oldPassword: 'old', newPassword: 'newpass', confirmation: 'newpass' })
  })

  it('POST /submissions uses exactly 7 fields including scenario, no context', async () => {
    vi.mocked(fetch)
      .mockResolvedValueOnce(new Response(JSON.stringify(envelope({ headerName: 'X-CSRF', token: 't' }))))
      .mockResolvedValueOnce(new Response(JSON.stringify(envelope({ submissionId: '1' }))))

    await submitSolution({
      problemId: '2',
      readVersionId: '7',
      language: 'JAVA_21',
      environmentId: 'java21',
      sourceCode: 'class Main {}',
      requestKey: 'key',
      scenario: 'PRACTICE',
    })
    expect(vi.mocked(fetch).mock.calls[1]![0]).toBe('/api/v1/submissions')
    expect(lastBody()).toEqual({
      problemId: '2',
      readVersionId: '7',
      language: 'JAVA_21',
      environmentId: 'java21',
      sourceCode: 'class Main {}',
      requestKey: 'key',
      scenario: 'PRACTICE',
    })
  })

  it('POST /runs uses exactly 4 fields with customInput, no version/env/context', async () => {
    vi.mocked(fetch)
      .mockResolvedValueOnce(new Response(JSON.stringify(envelope({ headerName: 'X-CSRF', token: 't' }))))
      .mockResolvedValueOnce(new Response(JSON.stringify(envelope({ runId: '3' }))))

    await runSolution({
      problemId: '2',
      sourceCode: 'class Main {}',
      customInput: '1 2',
      requestKey: 'key',
    })
    expect(vi.mocked(fetch).mock.calls[1]![0]).toBe('/api/v1/runs')
    expect(lastBody()).toEqual({
      problemId: '2',
      sourceCode: 'class Main {}',
      customInput: '1 2',
      requestKey: 'key',
    })
  })
})
