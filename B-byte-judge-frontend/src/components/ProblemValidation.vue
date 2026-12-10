<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { AlertCircle, CheckCircle2, CircleSlash, Clock3, XCircle } from '@lucide/vue'
import { Alert, AlertDescription } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from '@/components/ui/table'
import { ApiError, clearCsrf, csrfHeader, requestIdSuffix, writeFailure } from '@/api/http'
import { ApiCode, errorAction, hasApiCode } from '@/lib/error-action'
import { artifactKindLabels } from '@/lib/problem-options'
import { formatShanghaiDateTime } from '@/lib/shanghai-time'
import { validationStartFailure } from '@/lib/validation-start'
import {
  getLatestValidation,
  getValidationCases,
  getValidationInvalidation,
  startValidation,
} from '@/api/validation'
import type {
  ValidationCaseResult,
  ValidationLanguage,
  ValidationStatus,
  ValidationStatusDetail,
  ValidationVerdict,
} from '@/types/api'

const props = defineProps<{
  problemId: string
  revision: number
  disabled: boolean
  environmentId: string
}>()

const emit = defineEmits<{
  'login-required': [requestId: string | null]
  'revision-conflict': [requestId: string | null]
  // 发布前置条件要读当前轮次状态，这里把读取结果交给父组件，避免再发一次 GET latest。
  'status-change': [detail: ValidationStatusDetail | null]
}>()

const statusLabels: Record<ValidationStatus, string> = {
  UNVERIFIED: '未验证',
  RUNNING: '验证中',
  PASSED: '通过',
  FAILED: '失败',
  INVALIDATED: '已失效',
}
const statusIcons = {
  UNVERIFIED: CircleSlash,
  RUNNING: Clock3,
  PASSED: CheckCircle2,
  FAILED: XCircle,
  INVALIDATED: AlertCircle,
}
const verdictLabels: Record<ValidationVerdict, string> = {
  AC: '答案正确',
  WA: '答案错误',
  CE: '编译错误',
  TLE: '时间超限',
  MLE: '内存超限',
  OLE: '输出超限',
  RE: '运行错误',
  SE: '平台错误',
}

const language: ValidationLanguage = 'JAVA_21'
const latest = ref<ValidationStatusDetail | null>(null)
const cases = ref<ValidationCaseResult[]>([])
const casesLoaded = ref(false)
const loadingStatus = ref(false)
const starting = ref(false)
const stale = ref(false)
const blocked = ref(false)
const invalidated = ref(false)
// 发起请求已送达但结果未知：只允许重新读取状态，不自动重发校验请求。
const startUnknown = ref(false)
const message = ref('')
let sequence = 0
let pollTimer: number | undefined

// 读取失败时状态未知，不显示成「未验证」。
const status = computed<ValidationStatus | null>(() => latest.value?.status ?? null)
const statusIcon = computed(() => (status.value ? statusIcons[status.value] : AlertCircle))
const statusLabel = computed(() => (status.value ? statusLabels[status.value] : '未知'))
const canStart = computed(
  () =>
    !props.disabled &&
    !starting.value &&
    !loadingStatus.value &&
    !stale.value &&
    !blocked.value &&
    !!props.environmentId,
)
const isInvalidated = computed(() => invalidated.value || status.value === 'INVALIDATED')

function formatTime(value: string | null): string {
  if (!value) return '—'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return value
  return formatShanghaiDateTime(date)
}

function stopPolling() {
  if (pollTimer !== undefined) {
    window.clearTimeout(pollTimer)
    pollTimer = undefined
  }
}

// 轮询间隔沿用既有实现；界面文案从这里取值，避免和真实间隔脱节。
const pollIntervalMs = 3000
const pollIntervalSeconds = pollIntervalMs / 1000

function schedulePoll(current: number) {
  stopPolling()
  pollTimer = window.setTimeout(() => {
    void refreshStatus(current, true)
  }, pollIntervalMs)
}

function requestSuffix(error: unknown): string {
  return requestIdSuffix(error instanceof ApiError ? error.requestId : null)
}

async function loadCases(roundId: string | number, signal: AbortSignal, current: number) {
  casesLoaded.value = false
  try {
    const value = await getValidationCases(props.problemId, roundId, signal)
    if (current === sequence) {
      cases.value = value
      casesLoaded.value = true
    }
  } catch (error) {
    if (current !== sequence) return
    cases.value = []
    casesLoaded.value = false
    if (hasApiCode(error, ApiCode.Unauthenticated)) {
      emit('login-required', error.requestId)
      message.value = `登录已失效，测试点结果未更新，请重新登录后返回本页。${requestSuffix(error)}`
    } else {
      message.value = `测试点结果读取失败，请重试。${requestSuffix(error)}`
    }
  }
}

// invalidation 端点失败不影响 latest 状态展示，此时以 latest.status 为准。
async function checkInvalidation(signal: AbortSignal, current: number) {
  try {
    const value = await getValidationInvalidation(props.problemId, signal)
    if (current === sequence) invalidated.value = value.invalidated
  } catch {
    if (current === sequence) invalidated.value = false
  }
}

async function refreshStatus(current: number, silent = false) {
  stopPolling()
  if (!silent) loadingStatus.value = true
  try {
    const signal = AbortSignal.timeout(15000)
    void checkInvalidation(signal, current)
    const value = await getLatestValidation(props.problemId, signal)
    if (current !== sequence) return
    latest.value = value
    stale.value = false
    const roundId = value.status === 'UNVERIFIED' ? null : value.roundId
    if (roundId) {
      await loadCases(roundId, signal, current)
      if (current !== sequence) return
    } else {
      cases.value = []
      casesLoaded.value = true
    }
    if (current === sequence && value.status === 'RUNNING') schedulePoll(current)
    if (current === sequence && silent && message.value.startsWith('校验已发起'))
      message.value = '校验已发起，状态已更新。'
  } catch (error) {
    if (current !== sequence) return
    if (hasApiCode(error, ApiCode.Unauthenticated)) {
      emit('login-required', error.requestId)
      message.value = `登录已失效，校验状态未更新，请重新登录后返回本页。${requestSuffix(error)}`
    } else {
      message.value = `校验状态读取失败，请稍后重试。${requestSuffix(error)}`
      if (latest.value?.status === 'RUNNING') schedulePoll(current)
    }
  } finally {
    if (current === sequence) loadingStatus.value = false
  }
}

async function start() {
  if (!canStart.value) return
  const current = sequence
  const revision = props.revision
  starting.value = true
  stale.value = false
  startUnknown.value = false
  message.value = ''
  let sent = false
  try {
    const headers = await csrfHeader()
    if (current !== sequence || revision !== props.revision) return
    sent = true
    // 校验是同步长请求：服务端跑完全部测试点才回答，因此先说明等待预期与离开页面的后果。
    message.value =
      '校验请求已发出：同步校验最长可能需要数分钟，期间可以离开本页。系统不会自动重试，返回本页时会读取当前轮次状态。'
    const round = await startValidation(
      props.problemId,
      { language, environmentId: props.environmentId, expectedRevision: revision },
      headers,
    )
    if (current !== sequence || revision !== props.revision) return
    if (round.draftRevision !== revision) throw new Error('校验响应修订号不匹配')
    // 只使用 D4 声明的四个返回字段，其余由 GET latest 填充。
    latest.value = {
      status: round.status,
      roundId: round.roundId,
      draftRevision: round.draftRevision,
      contentDigest: round.contentDigest,
      language: null,
      environmentId: null,
      startedAt: null,
      finishedAt: null,
      resultSummary: null,
      failureReason: null,
    }
    cases.value = []
    casesLoaded.value = false
    stale.value = false
    message.value = '校验已发起，正在读取最新状态。'
    await refreshStatus(current, true)
  } catch (error) {
    if (current !== sequence) return
    const failure = writeFailure(error)
    const suffix = requestSuffix(error)
    if (hasApiCode(error, ApiCode.Unauthenticated)) {
      emit('login-required', error.requestId)
      message.value = `登录已失效，校验未发起。请重新登录后返回本页。${suffix}`
    } else if (failure.kind === 'csrf') {
      clearCsrf()
      try {
        await csrfHeader(true)
        if (current !== sequence) return
        message.value = `安全凭据已更新，请手动再次发起校验。${suffix}`
      } catch (refreshError) {
        if (current !== sequence) return
        if (hasApiCode(refreshError, ApiCode.Unauthenticated))
          emit('login-required', refreshError.requestId)
        message.value = `暂时无法更新安全凭据，请稍后手动重试校验。${suffix}`
      }
    } else if (hasApiCode(error, ApiCode.RevisionConflict)) {
      stale.value = true
      emit('revision-conflict', error.requestId)
      message.value = `${errorAction(error).message}，本次校验未发起，请重新读取草稿后再校验。${suffix}`
    } else if (failure.kind === 'rejected' && error instanceof ApiError) {
      if (hasApiCode(error, ApiCode.BadRequest)) {
        message.value = `${error.message || '当前草稿不满足校验条件，请补齐后重试。'}${suffix}`
      } else if (hasApiCode(error, ApiCode.Forbidden, ApiCode.NotFound)) {
        blocked.value = true
        message.value = `${errorAction(error).message}，已停止校验。${suffix}`
      } else if (hasApiCode(error, ApiCode.PayloadTooLarge, ApiCode.CaseLimit) || error.message) {
        message.value = `${error.message}${suffix}`
      } else {
        message.value = `服务器拒绝了本次校验，请稍后重试。${suffix}`
      }
    } else {
      // 凭据没拿到 = 请求未送达；已发出但没拿到响应 = 已送达但结果未知。
      // 两种情况都不自动重发 POST，只用一次 GET latest 确认当前轮次。
      const outcome = validationStartFailure(error, sent)
      message.value = `${outcome.message}${suffix}`
      if (outcome.delivery === 'sent-unknown') {
        startUnknown.value = true
        void refreshStatus(current, true)
      }
    }
  } finally {
    starting.value = false
  }
}

function recheckAfterUnknown() {
  if (starting.value || loadingStatus.value) return
  startUnknown.value = false
  void refreshStatus(sequence, true)
}

watch(
  () => [props.problemId, props.revision],
  () => {
    sequence++
    stopPolling()
    starting.value = false
    latest.value = null
    cases.value = []
    casesLoaded.value = false
    stale.value = false
    blocked.value = false
    invalidated.value = false
    startUnknown.value = false
    message.value = ''
    void refreshStatus(sequence)
  },
  { immediate: true },
)
// 离开页面再回来时，上面的 watch 用 GET latest 恢复当前轮次；这里把同一份状态交给父组件，
// 让发布前置条件与本区块显示的是同一轮次，而不是各读一次。
watch(latest, (value) => emit('status-change', value), { immediate: true })
onBeforeUnmount(() => {
  sequence++
  stopPolling()
})
</script>

<template>
  <section
    class="mt-5 grid min-w-0 gap-4 rounded-[12px] border p-5"
    aria-labelledby="validation-heading"
  >
    <div class="flex flex-wrap items-center justify-between gap-3">
      <h2 id="validation-heading" class="text-base font-semibold">发布校验状态</h2>
      <div class="flex items-center gap-2" role="status" aria-live="polite">
        <component :is="statusIcon" class="size-4" aria-hidden="true" />
        <Badge
          :variant="
            status === 'PASSED'
              ? 'default'
              : status === 'FAILED' || status === 'INVALIDATED'
                ? 'destructive'
                : 'secondary'
          "
        >
          {{ statusLabel }}
        </Badge>
      </div>
    </div>
    <Alert v-if="isInvalidated" variant="destructive">
      <AlertDescription>修改后旧验证已失效，请重新校验。</AlertDescription>
    </Alert>
    <p v-if="starting" class="text-muted-foreground text-sm" role="status">
      正在等待同步校验结果，最长可能需要数分钟；可以离开本页，返回时会读取当前轮次状态。
    </p>
    <p v-else-if="status === 'RUNNING'" class="text-muted-foreground text-sm" role="status">
      校验进行中：页面每 {{ pollIntervalSeconds }} 秒读取一次最新状态，离开本页不会中断校验，返回后继续读取。
    </p>
    <p v-if="message" class="text-sm wrap-anywhere" role="status">{{ message }}</p>
    <dl class="grid gap-2 text-sm sm:grid-cols-2">
      <div>
        <dt class="text-muted-foreground">草稿修订号</dt>
        <dd class="wrap-anywhere">{{ latest?.draftRevision ?? revision }}</dd>
      </div>
      <div>
        <dt class="text-muted-foreground">语言</dt>
        <dd>Java 21（{{ language }}）</dd>
      </div>
      <div>
        <dt class="text-muted-foreground">环境标识</dt>
        <dd class="wrap-anywhere">{{ latest?.environmentId ?? environmentId ?? '—' }}</dd>
      </div>
      <div>
        <dt class="text-muted-foreground">内容摘要</dt>
        <dd class="wrap-anywhere break-all">{{ latest?.contentDigest ?? '—' }}</dd>
      </div>
      <div>
        <dt class="text-muted-foreground">开始时间</dt>
        <dd>{{ formatTime(latest?.startedAt ?? null) }}</dd>
      </div>
      <div>
        <dt class="text-muted-foreground">结束时间</dt>
        <dd>{{ formatTime(latest?.finishedAt ?? null) }}</dd>
      </div>
      <div class="sm:col-span-2">
        <dt class="text-muted-foreground">结果摘要</dt>
        <dd class="wrap-anywhere">{{ latest?.resultSummary ?? '—' }}</dd>
      </div>
      <div class="sm:col-span-2">
        <dt class="text-muted-foreground">失败原因</dt>
        <dd class="wrap-anywhere">{{ latest?.failureReason ?? '—' }}</dd>
      </div>
    </dl>
    <div class="flex flex-wrap items-center gap-2">
      <Button type="button" :disabled="!canStart" @click="start">
        {{ starting ? '正在等待校验结果…' : '发起校验' }}
      </Button>
      <Button
        v-if="startUnknown"
        type="button"
        variant="outline"
        :disabled="starting || loadingStatus"
        @click="recheckAfterUnknown"
      >
        重新读取校验状态
      </Button>
      <p v-if="!environmentId" class="text-muted-foreground mt-2 text-sm">
        尚未配置 Java 21 环境标识，无法发起校验。
      </p>
    </div>
    <section
      v-if="latest?.roundId"
      class="grid gap-2 border-t pt-4"
      aria-labelledby="validation-cases-heading"
    >
      <h3 id="validation-cases-heading" class="text-sm font-semibold">逐测试点结果</h3>
      <p v-if="!casesLoaded" class="text-muted-foreground text-sm">测试点结果尚未读取。</p>
      <p v-else-if="!cases.length" class="text-muted-foreground text-sm">暂无测试点结果。</p>
      <Table v-else>
        <TableHeader>
          <TableRow>
            <TableHead>测试点</TableHead>
            <TableHead>类型</TableHead>
            <TableHead>组号</TableHead>
            <TableHead>展示顺序</TableHead>
            <TableHead>判定</TableHead>
            <TableHead>失败原因</TableHead>
          </TableRow>
        </TableHeader>
        <TableBody>
          <TableRow v-for="item in cases" :key="item.caseNo">
            <TableCell>{{ item.caseNo }}</TableCell>
            <TableCell>{{ artifactKindLabels[item.kind] ?? item.kind }}</TableCell>
            <TableCell>{{ item.caseOrder }}</TableCell>
            <TableCell>{{ item.displayOrder }}</TableCell>
            <TableCell>
              <template v-if="item.verdict"
                >{{ verdictLabels[item.verdict] }} {{ item.verdict }}</template
              >
              <template v-else>未执行</template>
            </TableCell>
            <TableCell class="wrap-anywhere">
              {{ item.failureReason ?? item.evidenceSummary ?? '—' }}
            </TableCell>
          </TableRow>
        </TableBody>
      </Table>
    </section>
  </section>
</template>
