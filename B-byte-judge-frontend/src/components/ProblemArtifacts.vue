<script setup lang="ts">
import { computed, reactive, ref, shallowRef, watch } from 'vue'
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
import type { ArtifactManifest, ArtifactOrderItem } from '@/types/api'
import { artifactKindLabels } from '@/lib/problem-options'
import {
  buildOrderChanges,
  parseDisplayOrder,
  replacementFileError,
} from '@/lib/artifact-maintenance'

const props = defineProps<{
  artifacts: ArtifactManifest[]
  disabled: boolean
  busy: boolean
  canRefresh: boolean
  message: string
  registeredId: string
  maintenanceBusy: boolean
  canRecheckMaintenance: boolean
}>()

const emit = defineEmits<{
  upload: [value: ArtifactUpload]
  refresh: []
  replace: [value: { artifactId: string; file: File }]
  remove: [artifactId: string]
  reorder: [items: ArtifactOrderItem[]]
  recheckMaintenance: []
}>()

const kind = ref<ArtifactKind>('SAMPLE_INPUT')
const caseOrder = ref<string | number>(1)
const displayOrder = ref<string | number>(0)
const file = shallowRef<File | null>(null)
const fileInput = ref<HTMLInputElement | null>(null)
const orderDrafts = reactive<Record<string, string>>({})
const replacementError = ref('')
const maxFileSize = 1024 * 1024

const locked = computed(() => props.disabled || props.busy || props.maintenanceBusy)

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

watch(
  () =>
    props.artifacts.map((artifact) => `${artifact.artifactId}:${artifact.displayOrder}`).join('|'),
  () => {
    for (const id of Object.keys(orderDrafts)) delete orderDrafts[id]
    for (const artifact of props.artifacts)
      orderDrafts[artifact.artifactId] = String(artifact.displayOrder)
    replacementError.value = ''
  },
  { immediate: true },
)

const orderChanges = computed(() =>
  buildOrderChanges(
    props.artifacts,
    props.artifacts.map((artifact) => ({
      artifactId: artifact.artifactId,
      displayOrder: orderDrafts[artifact.artifactId] ?? String(artifact.displayOrder),
    })),
  ),
)

function orderInputId(artifactId: string) {
  return `artifact-order-${artifactId}`
}

function orderInvalid(artifactId: string): boolean {
  return parseDisplayOrder(orderDrafts[artifactId]) === null
}

function selectFile(event: Event) {
  file.value = (event.target as HTMLInputElement).files?.item(0) ?? null
}

function submit() {
  if (locked.value || !file.value || error.value) return
  emit('upload', {
    file: file.value,
    kind: kind.value,
    caseOrder: Number(caseOrder.value),
    displayOrder: Number(displayOrder.value),
  })
}

function chooseReplacement(artifact: ArtifactManifest, event: Event) {
  const input = event.target as HTMLInputElement
  const selected = input.files?.item(0) ?? null
  input.value = ''
  replacementError.value = replacementFileError(selected)
  if (replacementError.value || !selected) return
  emit('replace', { artifactId: artifact.artifactId, file: selected })
}

function removeArtifact(artifact: ArtifactManifest) {
  if (locked.value) return
  const confirmed = window.confirm(
    `确认删除测试数据「${artifact.fileName}」（第 ${artifact.caseOrder} 组）？删除后立即生效，该槽位可重新上传。`,
  )
  if (confirmed) emit('remove', artifact.artifactId)
}

function saveOrder() {
  if (locked.value || orderChanges.value.error || !orderChanges.value.items.length) return
  emit('reorder', orderChanges.value.items)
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
      <fieldset :disabled="locked" class="grid min-w-0 gap-3">
        <legend class="sr-only">上传测试数据文件</legend>
        <div class="grid gap-3 sm:grid-cols-[minmax(0,2fr)_minmax(0,1fr)_minmax(0,1fr)]">
          <div class="grid min-w-0 gap-2">
            <Label for="artifact-kind">文件类型</Label>
            <Select v-model="kind" :disabled="locked">
              <SelectTrigger id="artifact-kind" class="w-full"><SelectValue /></SelectTrigger>
              <SelectContent>
                <SelectItem
                  v-for="(label, value) in artifactKindLabels"
                  :key="value"
                  :value="value"
                >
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
          v-if="error && !locked"
          id="artifact-error"
          class="text-destructive text-sm"
          role="status"
        >
          {{ error }}
        </p>
        <div>
          <Button type="submit" :disabled="locked || !file || !!error">
            {{ busy ? '正在处理…' : '上传文件' }}
          </Button>
        </div>
      </fieldset>
    </form>
    <p v-if="message" class="text-sm wrap-anywhere" role="status">{{ message }}</p>
    <div v-if="canRefresh || canRecheckMaintenance" class="flex flex-wrap gap-2">
      <Button
        v-if="canRefresh"
        type="button"
        variant="outline"
        :disabled="busy || maintenanceBusy"
        @click="emit('refresh')"
      >
        重新读取测试数据清单
      </Button>
      <Button
        v-if="canRecheckMaintenance"
        type="button"
        variant="outline"
        :disabled="busy || maintenanceBusy"
        @click="emit('recheckMaintenance')"
      >
        重新读取清单确认维护结果
      </Button>
    </div>
    <section class="grid gap-2 border-t pt-4" aria-labelledby="artifact-list-heading">
      <h3 id="artifact-list-heading" class="text-sm font-semibold">测试数据清单</h3>
      <p v-if="!artifacts.length" class="text-muted-foreground text-sm">尚未登记测试数据。</p>
      <fieldset v-else :disabled="locked" class="grid min-w-0 gap-2">
        <legend class="sr-only">维护测试数据</legend>
        <ul class="divide-y">
          <li
            v-for="artifact in artifacts"
            :key="artifact.artifactId"
            class="grid gap-2 py-2 text-sm wrap-anywhere sm:grid-cols-[minmax(0,2fr)_minmax(0,1fr)]"
          >
            <div class="grid min-w-0 gap-1">
              <p>
                {{ artifactKindLabels[artifact.kind as ArtifactKind] ?? artifact.kind }} · 第
                {{ artifact.caseOrder }} 组 · {{ artifact.fileName }} · {{ artifact.byteSize }} 字节
              </p>
              <small class="text-muted-foreground">SHA-256：{{ artifact.contentDigest }}</small>
            </div>
            <div class="grid min-w-0 gap-2">
              <div class="grid gap-1">
                <Label :for="orderInputId(artifact.artifactId)">展示顺序</Label>
                <Input
                  :id="orderInputId(artifact.artifactId)"
                  v-model="orderDrafts[artifact.artifactId]"
                  type="number"
                  min="0"
                  max="10000"
                  :aria-invalid="orderInvalid(artifact.artifactId)"
                />
              </div>
              <div class="flex flex-wrap items-center gap-2">
                <Label :for="`artifact-replace-${artifact.artifactId}`" class="sr-only"
                  >替换 {{ artifact.fileName }}</Label
                >
                <input
                  :id="`artifact-replace-${artifact.artifactId}`"
                  type="file"
                  class="border-input min-w-0 max-w-full rounded-md border px-3 py-1.5 text-sm file:mr-3 file:font-medium disabled:opacity-50"
                  @change="chooseReplacement(artifact, $event)"
                />
                <Button type="button" variant="outline" @click="removeArtifact(artifact)">
                  删除
                </Button>
              </div>
            </div>
          </li>
        </ul>
        <p v-if="replacementError && !locked" class="text-destructive text-sm" role="status">
          {{ replacementError }}
        </p>
        <p v-if="orderChanges.error && !locked" class="text-destructive text-sm" role="status">
          {{ orderChanges.error }}
        </p>
        <div>
          <Button
            type="button"
            variant="outline"
            :disabled="locked || !!orderChanges.error || !orderChanges.items.length"
            @click="saveOrder"
          >
            {{ maintenanceBusy ? '正在处理…' : '保存展示顺序' }}
          </Button>
        </div>
      </fieldset>
    </section>
  </section>
</template>
