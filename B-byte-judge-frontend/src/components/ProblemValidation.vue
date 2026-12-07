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
import { ApiError, clearCsrf, csrfHeader, writeFailure } from '@/api/http'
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
const kindLabels: Record<string, string> = {
  SAMPLE_INPUT: '样例输入',
  SAMPLE_OUTPUT: '样例期望输出',
  HIDDEN_INPUT: '隐藏输入',
  HIDDEN_OUTPUT: '隐藏期望输出',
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
const loadingStatus = ref(false)
const starting = ref(false)
const stale = ref(false)
const message = ref('')
let sequence = 0
let pollTimer: number | undefined

const status = computed<ValidationStatus>(() => latest.value?.status ?? 'UNVERIFIED')
const statusIcon = computed(() => statusIcons[status.value])
const statusLabel = computed(() => statusLabels[status.value])
const canStart = computed(
  () =>
    !props.disabled &&
    !starting.value &&
    !loadingStatus.value &&
    !stale.value &&
    !!props.environmentId,
)
const isInvalidated = computed(() => status.value === 'INVALIDATED')

function formatTime(value: string | null): string {
  if (!value) return '—'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return value
  return new Intl.DateTimeFormat('zh-CN', {
    timeZone: 'Asia/Shanghai',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    hour12: false,
  }).format(date)
}

function stopPolling() {
  if (pollTimer !== undefined) {
    window.clearTimeout(pollTimer)
    pollTimer = undefined
  }
}

function schedulePoll(current: number) {
  stopPolling()
  pollTimer = window.setTimeout(() => {
    void refreshStatus(current, true)
  }, 3000)
}

function requestSuffix(error: unknown): string {
  return error instanceof ApiError && error.requestId ? ` 请求编号：${error.requestId}` : ''
}

// D4 未冻结 invalidation 响应字段名；这里只核对接口可达，失效判定以 latest.status 为准。
async function checkInvalidation(current: number, signal: AbortSignal) {
  await getValidationInvalidation(props.problemId, signal)
  return current === sequence
}

async function loadCases(roundId: string, signal: AbortSignal, current: number) {
  try {
    cases.value = await getValidationCases(props.problemId, roundId, signal)
  } catch {
    if (current === sequence) cases.value = []
  }
}

async function refreshStatus(current: number, silent = false) {
  stopPolling()
  if (!silent) loadingStatus.value = true
  try {
    const signal = AbortSignal.timeout(15000)
    const [value] = await Promise.all([
      getLatestValidation(props.problemId, signal),
      checkInvalidation(current, signal),
    ])
    if (current !== sequence) return
    latest.value = value
    stale.value = false
    const roundId = value.status === 'UNVERIFIED' ? null : value.roundId
    if (roundId) {
      await loadCases(roundId, signal, current)
      if (current !== sequence) return
      if (value.status === 'RUNNING') schedulePoll(current)
    } else {
      cases.value = []
    }
    if (current === sequence && silent && message.value.startsWith('校验已发起'))
      message.value = '校验已发起，状态已更新。'
  } catch (error) {
    if (current !== sequence) return
    if (error instanceof ApiError && error.code === 40100) {
      emit('login-required', error.requestId)
      message.value = `登录已失效，校验状态未更新，请重新登录后返回本页。${requestSuffix(error)}`
    } else {
      message.value = `校验状态读取失败，请稍后重试。${requestSuffix(error)}`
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
  message.value = ''
  let sent = false
  try {
    const headers = await csrfHeader()
    if (current !== sequence || revision !== props.revision) return
    sent = true
    const round = await startValidation(
      props.problemId,
      {
        language,
        environmentId: props.environmentId,
        expectedRevision: revision,
      },
      headers,
    )
    if (current !== sequence || revision !== props.revision) return
    if (
      !round ||
      typeof round.roundId !== 'string' ||
      round.draftRevision !== revision ||
      round.language !== language ||
      round.environmentId !== props.environmentId ||
      !['RUNNING', 'PASSED', 'FAILED', 'INVALIDATED'].includes(round.status)
    )
      throw new Error('校验响应格式异常')
    latest.value = round
    stale.value = false
    message.value = '校验已发起，正在读取最新状态。'
    await refreshStatus(current, true)
  } catch (error) {
    if (current !== sequence) return
    const failure = writeFailure(error)
    const suffix = requestSuffix(error)
    if (error instanceof ApiError && error.code === 40100) {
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
        if (refreshError instanceof ApiError && refreshError.code === 40100)
          emit('login-required', refreshError.requestId)
        message.value = `暂时无法更新安全凭据，请稍后手动重试校验。${suffix}`
      }
    } else if (error instanceof ApiError && error.code === 40910) {
      stale.value = true
      emit('revision-conflict', error.requestId)
      message.value = `草稿已有新修订，本次校验未发起，请重新读取草稿后再校验。${suffix}`
    } else if (failure.kind === 'rejected' && error instanceof ApiError) {
      if (error.code === 40000) {
        message.value = `${error.message || '当前草稿不满足校验条件，请补齐后重试。'}${suffix}`
      } else if (error.code === 40300) {
        message.value = `当前账号没有管理员权限，已停止校验。${suffix}`
      } else if (error.code === 40400) {
        message.value = `题目已不存在或不可编辑，已停止校验。${suffix}`
      } else {
        message.value = `服务器拒绝了本次校验，请稍后重试。${suffix}`
      }
    } else if (!sent) {
      message.value = `未能获取安全凭据，请稍后手动重试校验。${suffix}`
    } else {
      message.value = `校验结果待确认：本次请求可能未生效，正在读取最新状态。${suffix}`
      void refreshStatus(current, true)
    }
  } finally {
    if (current === sequence) starting.value = false
  }
}

watch(
  () => [props.problemId, props.revision],
  () => {
    sequence++
    stopPolling()
    latest.value = null
    cases.value = []
    stale.value = false
    message.value = ''
    void refreshStatus(sequence)
  },
  { immediate: true },
)
onBeforeUnmount(stopPolling)
</script>

<template>
  <section
    class="mt-5 grid min-w-0 gap-4 rounded-[12px] border p-5"
    aria-labelledby="validation-heading"
  >
    <div class="flex flex-wrap items-center justify-between gap-3">
      <h2 id="validation-heading" class="text-base font-semibold">发布校验状态</h2>
      <div class="flex items-center gap-2">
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
    <div>
      <Button type="button" :disabled="!canStart" @click="start">
        {{ starting ? '正在发起校验…' : '发起校验' }}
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
      <p v-if="!cases.length" class="text-muted-foreground text-sm">暂无测试点结果。</p>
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
            <TableCell>{{ kindLabels[item.kind] ?? item.kind }}</TableCell>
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
