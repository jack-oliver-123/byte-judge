import { beforeEach, describe, expect, it } from 'vitest'
import { effectScope, nextTick, watchEffect } from 'vue'
import {
  clearPublicationHistory,
  hasPublishedHistory,
  rememberPublished,
} from './publication-history'

beforeEach(() => clearPublicationHistory())

describe('publication history cache', () => {
  it('only reports problems it actually has evidence for', () => {
    expect(hasPublishedHistory('100')).toBe(false)
    rememberPublished('100')
    expect(hasPublishedHistory('100')).toBe(true)
    expect(hasPublishedHistory('101')).toBe(false)
  })

  it('is idempotent because everPublished only ever turns on', () => {
    rememberPublished('100')
    rememberPublished('100')
    expect(hasPublishedHistory('100')).toBe(true)
  })

  it('drives reactive reads so a withdrawn row relabels without a reload', async () => {
    const seen: boolean[] = []
    const scope = effectScope()
    scope.run(() => {
      watchEffect(() => seen.push(hasPublishedHistory('100')))
    })
    expect(seen).toEqual([false])

    rememberPublished('100')
    await nextTick()
    expect(seen.at(-1)).toBe(true)
    scope.stop()
  })

  it('drops every fact when the admin session changes', () => {
    rememberPublished('100')
    rememberPublished('101')
    clearPublicationHistory()
    expect(hasPublishedHistory('100')).toBe(false)
    expect(hasPublishedHistory('101')).toBe(false)
  })
})
