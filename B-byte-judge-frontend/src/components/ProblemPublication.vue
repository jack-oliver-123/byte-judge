<script setup lang="ts">
import { computed, ref } from 'vue'
import { CheckCircle2, CircleSlash, LoaderCircle } from '@lucide/vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import {
  AlertDialog,
  AlertDialogAction,
  AlertDialogCancel,
  AlertDialogContent,
  AlertDialogDescription,
  AlertDialogFooter,
  AlertDialogHeader,
  AlertDialogTitle,
} from '@/components/ui/alert-dialog'
import { formatShanghaiDateTime } from '@/lib/shanghai-time'
import { problemStatusTag, publicationGate, type PublicationFailure } from '@/lib/publication'
import type {
  ProblemStatus,
  PublicationView,
  ValidationStatusDetail,
} from '@/types/api'

const props = defineProps<{
  problemNo: number
  title: string
  revision: number
  status: ProblemStatus
  environmentId: string
  validation: ValidationStatusDetail | null
  hasProgram: boolean
  dirty: boolean
  disabled: boolean
  state: PublicationView | null
  loading: boolean
  busy: 'publish' | 'withdraw' | null
  message: string
  failure: PublicationFailure | null
  needsConfirm: boolean
  blocked: boolean
}>()

const emit = defineEmits<{
  publish: []
  withdraw: []
  recheck: []
  'reload-draft': []
  'goto-validation': []
}>()

const publishOpen = ref(false)
const withdrawOpen = ref(false)
const withdrawSection = ref<HTMLElement | null>(null)

const statusTag = computed(() => problemStatusTag(props.status))
const gate = computed(() =>
  publicationGate({
    revision: props.revision,
    validation: props.validation,
    hasProgram: props.hasProgram,
    environmentId: props.environmentId,
    status: props.status,
    dirty: props.dirty,
    frozen: props.disabled || props.blocked,
    busy: props.busy !== null,
  }),
)
const served = computed(() => props.state?.version ?? null)
const withdrawing = computed(() => props.busy === 'withdraw')
const publishing = computed(() => props.busy === 'publish')
const confirmDisabled = computed(() => !gate.value.canPublish || publishing.value)

function formatTime(value: string | null): string {
  if (!value) return '—'
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? value : formatShanghaiDateTime(date)
}

function openPublish() {
  if (!gate.value.canPublish) return
  publishOpen.value = true
}

function confirmPublish() {
  publishOpen.value = false
  emit('publish')
}

function openWithdraw() {
  if (!gate.value.canWithdraw) return
  withdrawOpen.value = true
}

function confirmWithdraw() {
  withdrawOpen.value = false
  emit('withdraw')
}

function runFailureAction() {
  const failure = props.failure
  if (!failure) return
  if (failure.action === 'reload-draft') emit('reload-draft')
  else if (failure.action === 'goto-validation') emit('goto-validation')
  else if (failure.action === 'withdraw-first') {
    if (gate.value.canWithdraw) withdrawOpen.value = true
    else withdrawSection.value?.scrollIntoView({ block: 'center' })
  }
}

const failureActionLabels = {
  'reload-draft': '重新读取草稿',
  'goto-validation': '前往校验区块',
  'withdraw-first': '前往下架',
  retry: '重新读取发布状态',
} as const
</script>

<template>
  <section
    class="mt-5 grid min-w-0 gap-4 rounded-[12px] border p-5"
    aria-labelledby="publication-heading"
  >
    <div class="flex flex-wrap items-center justify-between gap-3">
      <h2 id="publication-heading" class="text-base font-semibold">发布</h2>
      <div class="flex items-center gap-2" role="status" aria-live="polite">
        <Badge :variant="statusTag.tone === 'published' ? 'default' : 'secondary'">
          {{ statusTag.label }}
        </Badge>
        <span v-if="loading" class="text-muted-foreground text-sm">正在读取发布状态…</span>
      </div>
    </div>

    <dl v-if="served" class="grid gap-2 text-sm sm:grid-cols-2">
      <div>
        <dt class="text-muted-foreground">在服版本</dt>
        <dd>V{{ served.versionNo }}（{{ served.status === 'PUBLISHED' ? '在服' : '已下架' }}）</dd>
      </div>
      <div>
        <dt class="text-muted-foreground">草稿修订号</dt>
        <dd>r{{ served.draftRevision }}</dd>
      </div>
      <div>
        <dt class="text-muted-foreground">语言 / 环境</dt>
        <dd class="wrap-anywhere">{{ served.language }} · {{ served.environmentId }}</dd>
      </div>
      <div>
        <dt class="text-muted-foreground">校验轮次</dt>
        <dd class="wrap-anywhere">{{ served.validationRoundId }}</dd>
      </div>
      <div>
        <dt class="text-muted-foreground">发布时间</dt>
        <dd>{{ formatTime(served.publishedAt) }}</dd>
      </div>
      <div>
        <dt class="text-muted-foreground">下架时间</dt>
        <dd>{{ formatTime(served.withdrawnAt) }}</dd>
      </div>
      <div class="sm:col-span-2">
        <dt class="text-muted-foreground">内容指纹</dt>
        <dd class="wrap-anywhere break-all">{{ served.contentDigest }}</dd>
      </div>
    </dl>
    <p v-else-if="!loading" class="text-muted-foreground text-sm">
      当前没有在服版本。发布后会形成不可变版本，并冻结这份草稿的修订号与内容指纹。
    </p>

    <section class="grid gap-2" aria-labelledby="publication-gate-heading">
      <h3 id="publication-gate-heading" class="text-sm font-semibold">发布前置条件</h3>
      <ul class="grid gap-2 text-sm">
        <li
          v-for="item in gate.prerequisites"
          :key="item.key"
          class="flex items-start gap-2"
          :data-met="item.met"
        >
          <CheckCircle2 v-if="item.met" class="mt-0.5 size-4 shrink-0" aria-hidden="true" />
          <CircleSlash v-else class="text-muted-foreground mt-0.5 size-4 shrink-0" aria-hidden="true" />
          <span class="wrap-anywhere">
            <span class="font-medium">{{ item.label }}</span>
            <span :class="item.met ? 'text-muted-foreground' : 'text-destructive'">
              ：{{ item.detail }}
            </span>
          </span>
        </li>
      </ul>
    </section>

    <div class="flex flex-wrap items-center gap-2">
      <Button type="button" :disabled="confirmDisabled" @click="openPublish">
        <LoaderCircle v-if="publishing" class="spin" />
        {{ publishing ? '正在发布…' : '发布' }}
      </Button>
      <Button
        v-if="status === 'PUBLISHED'"
        type="button"
        variant="outline"
        :disabled="!gate.canWithdraw"
        @click="openWithdraw"
      >
        {{ withdrawing ? '正在下架…' : '下架' }}
      </Button>
      <Button v-if="needsConfirm" type="button" variant="outline" @click="emit('recheck')">
        重新读取发布状态
      </Button>
    </div>

    <ul v-if="gate.blockers.length" class="text-muted-foreground grid gap-1 text-sm">
      <li v-for="blocker in gate.blockers" :key="blocker" class="wrap-anywhere">
        不能发布：{{ blocker }}
      </li>
    </ul>

    <Alert v-if="failure" variant="destructive">
      <AlertTitle>{{ failure.title }}</AlertTitle>
      <AlertDescription class="grid gap-2">
        <span class="wrap-anywhere">{{ failure.detail }}</span>
        <span>
          <Button type="button" variant="outline" size="sm" @click="runFailureAction">
            {{ failureActionLabels[failure.action] }}
          </Button>
        </span>
      </AlertDescription>
    </Alert>
    <p v-if="message" class="text-sm wrap-anywhere" role="status">{{ message }}</p>

    <section
      ref="withdrawSection"
      class="grid gap-2 border-t pt-4"
      aria-labelledby="publication-withdraw-heading"
    >
      <h3 id="publication-withdraw-heading" class="text-sm font-semibold">下架</h3>
      <p class="text-muted-foreground text-sm">
        下架不删除历史：版本行与审计记录保留，题目回到草稿状态，之后可以继续编辑或删除。
      </p>
      <p v-if="status !== 'PUBLISHED'" class="text-muted-foreground text-sm">
        当前没有在服版本，无需下架。
      </p>
    </section>

    <AlertDialog v-model:open="publishOpen">
      <AlertDialogContent>
        <AlertDialogHeader>
          <AlertDialogTitle>确认发布题号 {{ problemNo }}「{{ title }}」？</AlertDialogTitle>
          <AlertDialogDescription>
            将按草稿修订号 r{{ revision }} 的当前内容发布到环境
            {{ environmentId || '（未配置）' }}，语言 Java 21。发布后形成不可变版本，发布指针指向它；
            再次发布需要先下架。
          </AlertDialogDescription>
        </AlertDialogHeader>
        <AlertDialogFooter>
          <AlertDialogCancel>取消</AlertDialogCancel>
          <AlertDialogAction :disabled="confirmDisabled" @click="confirmPublish">
            确认发布
          </AlertDialogAction>
        </AlertDialogFooter>
      </AlertDialogContent>
    </AlertDialog>

    <AlertDialog v-model:open="withdrawOpen">
      <AlertDialogContent>
        <AlertDialogHeader>
          <AlertDialogTitle>确认下架题号 {{ problemNo }}「{{ title }}」？</AlertDialogTitle>
          <AlertDialogDescription>
            将下架当前在服版本{{ served ? ` V${served.versionNo}` : '' }}（草稿修订号 r{{
              served?.draftRevision ?? revision
            }}）。题目回到草稿状态，历史版本与审计记录保留；已受理的评测不受影响。
          </AlertDialogDescription>
        </AlertDialogHeader>
        <AlertDialogFooter>
          <AlertDialogCancel>取消</AlertDialogCancel>
          <AlertDialogAction
            class="bg-destructive hover:bg-destructive/90"
            :disabled="withdrawing || !gate.canWithdraw"
            @click="confirmWithdraw"
          >
            确认下架
          </AlertDialogAction>
        </AlertDialogFooter>
      </AlertDialogContent>
    </AlertDialog>
  </section>
</template>
