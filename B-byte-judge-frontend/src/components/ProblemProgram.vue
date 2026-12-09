<script setup lang="ts">
import { computed, ref, shallowRef, watch } from 'vue'
import { Button } from '@/components/ui/button'
import { Label } from '@/components/ui/label'
import { formatProgramSize, programFileError } from '@/api/program-payload'
import { formatShanghaiDateTime } from '@/lib/shanghai-time'
import type { DraftProgramView } from '@/types/api'

const props = defineProps<{
  program: DraftProgramView | null
  disabled: boolean
  busy: boolean
  canRefresh: boolean
  message: string
}>()

const emit = defineEmits<{
  upload: [file: File]
  replace: [file: File]
  remove: []
  recheck: []
}>()

const file = shallowRef<File | null>(null)
const fileInput = ref<HTMLInputElement | null>(null)

const locked = computed(() => props.disabled || props.busy)
const error = computed(() => (file.value ? programFileError(file.value) : ''))
const updatedAt = computed(() => {
  const value = props.program?.updatedAt
  if (!value) return '—'
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? value : formatShanghaiDateTime(date)
})

function selectFile(event: Event) {
  const input = event.target as HTMLInputElement
  file.value = input.files?.item(0) ?? null
}

function submit() {
  if (locked.value || !file.value || error.value) return
  if (props.program) emit('replace', file.value)
  else emit('upload', file.value)
}

function removeProgram() {
  if (locked.value) return
  const confirmed = window.confirm(
    '确认删除当前 Java 21 校验程序？删除后该草稿无法通过校验前置条件，槽位可重新上传。',
  )
  if (confirmed) emit('remove')
}

// 成功后父组件会带回新的程序元数据，这里把已提交的文件清掉，避免重复提交同一份内容。
watch(
  () => props.program?.contentDigest,
  () => {
    if (fileInput.value) fileInput.value.value = ''
    file.value = null
  },
)
</script>

<template>
  <section
    class="mt-5 grid min-w-0 gap-4 rounded-[12px] border p-5"
    aria-labelledby="program-heading"
  >
    <div class="flex flex-wrap items-center justify-between gap-3">
      <h2 id="program-heading" class="text-base font-semibold">校验程序</h2>
      <p class="text-muted-foreground text-sm">语言 Java 21（JAVA_21）· 单文件最多 1 MiB</p>
    </div>
    <dl v-if="program" class="grid gap-2 text-sm sm:grid-cols-2">
      <div>
        <dt class="text-muted-foreground">文件名</dt>
        <dd class="wrap-anywhere">{{ program.fileName }}</dd>
      </div>
      <div>
        <dt class="text-muted-foreground">大小</dt>
        <dd>{{ formatProgramSize(program.byteSize) }}</dd>
      </div>
      <div class="sm:col-span-2">
        <dt class="text-muted-foreground">SHA-256 摘要</dt>
        <dd class="wrap-anywhere break-all">{{ program.contentDigest }}</dd>
      </div>
      <div class="sm:col-span-2">
        <dt class="text-muted-foreground">更新时间</dt>
        <dd>{{ updatedAt }}</dd>
      </div>
    </dl>
    <p v-else class="text-muted-foreground text-sm">
      尚未上传校验程序。缺少校验程序时无法发起校验，也无法满足发布前置条件。
    </p>
    <form novalidate @submit.prevent="submit">
      <fieldset :disabled="locked" class="grid min-w-0 gap-3">
        <legend class="sr-only">上传或替换校验程序</legend>
        <div class="grid gap-2">
          <Label for="program-file">Java 21 校验程序文件</Label>
          <input
            id="program-file"
            ref="fileInput"
            type="file"
            accept=".java,text/plain"
            :aria-invalid="!!error"
            :aria-describedby="error ? 'program-help program-error' : 'program-help'"
            class="border-input min-w-0 w-full rounded-md border px-3 py-1.5 text-sm file:mr-3 file:font-medium disabled:opacity-50"
            @change="selectFile"
          />
          <p id="program-help" class="text-muted-foreground text-sm">
            {{
              program
                ? '替换只更新文件内容，语言与槽位保持不变，会生成新的草稿修订号。'
                : '首次上传会占用该语言的槽位；槽位已满时后端会拒绝，不会静默覆盖。'
            }}
          </p>
        </div>
        <p v-if="error && !locked" id="program-error" class="text-destructive text-sm" role="status">
          {{ error }}
        </p>
        <div class="flex flex-wrap gap-2">
          <Button type="submit" :disabled="locked || !file || !!error">
            {{ busy ? '正在处理…' : program ? '替换校验程序' : '上传校验程序' }}
          </Button>
          <Button v-if="program" type="button" variant="outline" :disabled="locked" @click="removeProgram">
            删除校验程序
          </Button>
        </div>
      </fieldset>
    </form>
    <p v-if="message" class="text-sm wrap-anywhere" role="status">{{ message }}</p>
    <div v-if="canRefresh">
      <Button type="button" variant="outline" :disabled="locked" @click="emit('recheck')">
        重新读取校验程序确认结果
      </Button>
    </div>
  </section>
</template>
