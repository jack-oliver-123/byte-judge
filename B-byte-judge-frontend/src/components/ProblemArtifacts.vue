<script setup lang="ts">
import { computed, ref, shallowRef, watch } from 'vue'
import type { ArtifactKind, ArtifactUpload } from '@/api/problems'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import {
  Select,
  SelectContent,
  SelectItem,
  SelectTrigger,
  SelectValue,
} from '@/components/ui/select'
import type { ArtifactManifest } from '@/types/api'

const props = defineProps<{
  artifacts: ArtifactManifest[]
  disabled: boolean
  busy: boolean
  canRefresh: boolean
  message: string
  registeredId: string
}>()

const emit = defineEmits<{
  upload: [value: ArtifactUpload]
  refresh: []
}>()

const kindLabels: Record<ArtifactKind, string> = {
  SAMPLE_INPUT: '样例输入',
  SAMPLE_OUTPUT: '样例期望输出',
  HIDDEN_INPUT: '隐藏输入',
  HIDDEN_OUTPUT: '隐藏期望输出',
}
const kind = ref<ArtifactKind>('SAMPLE_INPUT')
const caseOrder = ref<string | number>(1)
const displayOrder = ref<string | number>(0)
const file = shallowRef<File | null>(null)
const fileInput = ref<HTMLInputElement | null>(null)
const maxFileSize = 1024 * 1024

function groupKey(value: string, order: number) {
  return `${value.split('_')[0]}:${order}`
}

const error = computed(() => {
  if (!file.value) return ''
  const order = Number(caseOrder.value)
  const display = Number(displayOrder.value)
  if (!Number.isInteger(order) || order < 1 || order > 20) return '组号须为 1–20 的整数。'
  if (displayOrder.value === '' || !Number.isInteger(display) || display < 0 || display > 10000)
    return '展示顺序须为 0–10000 的整数。'
  if (
    props.artifacts.some((artifact) => artifact.kind === kind.value && artifact.caseOrder === order)
  )
    return '该槽位已有文件，请选择其他文件类型或组号。'
  const groups = new Set(
    props.artifacts.map((artifact) => groupKey(artifact.kind, artifact.caseOrder)),
  )
  if (groups.size >= 20 && !groups.has(groupKey(kind.value, order)))
    return '样例与隐藏数据已满 20 组，仍可补齐已有组的另一侧。'
  if (file.value && file.value.size > maxFileSize) return '单个文件不得超过 1 MiB。'
  return ''
})

function selectFile(event: Event) {
  file.value = (event.target as HTMLInputElement).files?.item(0) ?? null
}

function submit() {
  if (props.disabled || !file.value || error.value) return
  emit('upload', {
    file: file.value,
    kind: kind.value,
    caseOrder: Number(caseOrder.value),
    displayOrder: Number(displayOrder.value),
  })
}

watch(
  () => props.registeredId,
  () => {
    if (fileInput.value) fileInput.value.value = ''
    file.value = null
  },
)
</script>

<template>
  <section
    class="mt-5 grid min-w-0 gap-4 rounded-[12px] border p-5"
    aria-labelledby="artifact-heading"
  >
    <h2 id="artifact-heading" class="text-base font-semibold">测试数据</h2>
    <form novalidate @submit.prevent="submit">
      <fieldset :disabled="disabled" class="grid min-w-0 gap-3">
        <legend class="sr-only">上传测试数据文件</legend>
        <div class="grid gap-3 sm:grid-cols-[minmax(0,2fr)_minmax(0,1fr)_minmax(0,1fr)]">
          <div class="grid min-w-0 gap-2">
            <Label for="artifact-kind">文件类型</Label>
            <Select v-model="kind" :disabled="disabled">
              <SelectTrigger id="artifact-kind" class="w-full"><SelectValue /></SelectTrigger>
              <SelectContent>
                <SelectItem v-for="(label, value) in kindLabels" :key="value" :value="value">
                  {{ label }}
                </SelectItem>
              </SelectContent>
            </Select>
          </div>
          <div class="grid gap-2">
            <Label for="artifact-case-order">组号</Label>
            <Input id="artifact-case-order" v-model="caseOrder" type="number" min="1" max="20" />
          </div>
          <div class="grid gap-2">
            <Label for="artifact-display-order">展示顺序</Label>
            <Input
              id="artifact-display-order"
              v-model="displayOrder"
              type="number"
              min="0"
              max="10000"
            />
          </div>
        </div>
        <div class="grid gap-2">
          <Label for="artifact-file">测试数据文件</Label>
          <input
            id="artifact-file"
            ref="fileInput"
            type="file"
            :aria-invalid="!!error"
            :aria-describedby="error ? 'artifact-help artifact-error' : 'artifact-help'"
            class="border-input min-w-0 w-full rounded-md border px-3 py-1.5 text-sm file:mr-3 file:font-medium disabled:opacity-50"
            @change="selectFile"
          />
          <p id="artifact-help" class="text-muted-foreground text-sm">
            同类数据的输入和期望输出使用相同组号。单文件最多 1 MiB，允许空文件。
          </p>
        </div>
        <p
          v-if="error && !disabled"
          id="artifact-error"
          class="text-destructive text-sm"
          role="status"
        >
          {{ error }}
        </p>
        <div>
          <Button type="submit" :disabled="disabled || !file || !!error">
            {{ busy ? '正在处理…' : '上传文件' }}
          </Button>
        </div>
      </fieldset>
    </form>
    <p v-if="message" class="text-sm wrap-anywhere" role="status">{{ message }}</p>
    <div v-if="canRefresh">
      <Button type="button" variant="outline" :disabled="busy" @click="emit('refresh')">
        重新读取测试数据清单
      </Button>
    </div>
    <section class="grid gap-2 border-t pt-4" aria-labelledby="artifact-list-heading">
      <h3 id="artifact-list-heading" class="text-sm font-semibold">测试数据清单</h3>
      <p v-if="!artifacts.length" class="text-muted-foreground text-sm">尚未登记测试数据。</p>
      <ul v-else class="divide-y">
        <li
          v-for="artifact in artifacts"
          :key="artifact.artifactId"
          class="py-2 text-sm wrap-anywhere"
        >
          <p>
            {{ kindLabels[artifact.kind as ArtifactKind] ?? artifact.kind }} · 第
            {{ artifact.caseOrder }} 组 · {{ artifact.fileName }} · {{ artifact.byteSize }} 字节 ·
            展示顺序 {{ artifact.displayOrder }}
          </p>
          <small class="text-muted-foreground">SHA-256：{{ artifact.contentDigest }}</small>
        </li>
      </ul>
    </section>
  </section>
</template>
