import { createSSRApp, defineComponent, effectScope, h, ref } from 'vue'
import { renderToString } from 'vue/server-renderer'
import { expect, it } from 'vitest'
import {
  provideEditingLeaveState,
  registerEditingLeaveState,
  type EditingLeaveState,
} from './editing-guard'

async function mountLayout(...editors: Parameters<typeof registerEditingLeaveState>[0][]) {
  const scopes = editors.map(() => effectScope(true))
  let leaveState: ReturnType<typeof provideEditingLeaveState>
  const routeComponents = editors.map((state, index) =>
    defineComponent({
      setup() {
        scopes[index]!.run(() => registerEditingLeaveState(state))
        return () => h('main')
      },
    }),
  )
  await renderToString(
    createSSRApp({
      setup() {
        leaveState = provideEditingLeaveState()
        return () => routeComponents.map((routeComponent) => h(routeComponent))
      },
    }),
  )
  return { leaveState: leaveState!, scopes }
}

it('tracks the current editor per layout and clears only its own registration', async () => {
  const previous = ref<EditingLeaveState>('unsaved')
  const current = ref<EditingLeaveState>('busy')
  const other = ref<EditingLeaveState>('saved')
  const layout = await mountLayout(previous, current)
  const otherLayout = await mountLayout(other)
  try {
    expect(layout.leaveState.value).toBe('busy')
    expect(otherLayout.leaveState.value).toBe('saved')
    layout.scopes[0]!.stop()
    expect(layout.leaveState.value).toBe('busy')
    current.value = 'unsaved'
    expect(layout.leaveState.value).toBe('unsaved')
    layout.scopes[1]!.stop()
    expect(layout.leaveState.value).toBeNull()
    expect(otherLayout.leaveState.value).toBe('saved')
  } finally {
    for (const scope of [...layout.scopes, ...otherLayout.scopes]) scope.stop()
  }
})
