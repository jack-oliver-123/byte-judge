import {
  computed,
  inject,
  onScopeDispose,
  provide,
  shallowRef,
  type InjectionKey,
  type Ref,
} from 'vue'

export type EditingLeaveState = 'saved' | 'unsaved' | 'busy'

type EditorState = Readonly<Ref<EditingLeaveState | null>>
const registerEditorKey: InjectionKey<(state: EditorState) => () => void> = Symbol('draft editor')

export function provideEditingLeaveState() {
  const activeEditor = shallowRef<{ state: EditorState } | null>(null)
  provide(registerEditorKey, (state) => {
    const registration = { state }
    activeEditor.value = registration
    return () => {
      if (activeEditor.value === registration) activeEditor.value = null
    }
  })
  return computed(() => activeEditor.value?.state.value ?? null)
}

export function registerEditingLeaveState(state: EditorState) {
  const register = inject(registerEditorKey, null)
  if (register) onScopeDispose(register(state))
}
