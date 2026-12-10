<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { getRun } from '@/api/submissions'
import { errorAction, hasApiCode, ApiCode } from '@/lib/error-action'
import { POLL_INTERVAL_MS } from '@/lib/poll'
import { formatTime, verdictLabels, verdictType } from '@/lib/format'
import type { RunResult, Verdict } from '@/types/api'

const route = useRoute()
const result = ref<RunResult | null>(null)
const notice = ref('')
const loading = ref(true)
let timer: number | undefined
let generation = 0
let waitingPolls = 0
const MAX_WAITING_POLLS = 3 // 后端尚未接入 RUN 执行，WAITING 不会推进。

function stop() {
  if (timer !== undefined) window.clearTimeout(timer)
  timer = undefined
}

function schedule(current: number) {
  stop()
  timer = window.setTimeout(() => void refresh(current), POLL_INTERVAL_MS)
}

async function refresh(current: number) {
  try {
    const data = await getRun(String(route.params.id))
    if (current !== generation) return
    result.value = data
    // RUN 不比较答案，不会产生 AC；后端判题尚未接线，WAITING 有限次查询后停止。
    if (data.status === 'WAITING') {
      waitingPolls++
      if (waitingPolls < MAX_WAITING_POLLS) schedule(current)
      else notice.value = 'RUN 已受理，仍为 WAITING；后端尚未接入真实判题执行，暂无运行结果。'
    }
  } catch (error) {
    if (current !== generation) return
    notice.value = hasApiCode(error, ApiCode.Unauthenticated)
      ? '登录已失效，请重新登录后查看运行结果。'
      : errorAction(error).message
  } finally {
    if (current === generation) loading.value = false
  }
}

onMounted(() => {
  generation++
  void refresh(generation)
})
onBeforeUnmount(() => {
  generation++
  stop()
})
</script>

<template>
  <div v-loading="loading">
    <h1>运行结果</h1>
    <el-alert v-if="notice" :title="notice" type="warning" show-icon class="block" />
    <el-alert
      v-if="result?.status === 'WAITING'"
      type="info"
      :closable="false"
      class="block"
      title="RUN 已受理，当前为 WAITING；后端尚未接入真实判题执行，暂无运行结果。RUN 使用自定义输入，不产生 AC 判定。"
    />
    <el-descriptions v-if="result" :column="1" border>
      <el-descriptions-item label="运行编号">{{ result.id }}</el-descriptions-item>
      <el-descriptions-item label="题目 ID">{{ result.problemId }}</el-descriptions-item>
      <el-descriptions-item label="状态">{{ result.status }}</el-descriptions-item>
      <el-descriptions-item label="判定">
        <el-tag v-if="result.verdict" :type="verdictType(result.verdict)">
          {{ verdictLabels[result.verdict as Verdict] }}
        </el-tag>
        <template v-else>—（RUN 不比较答案）</template>
      </el-descriptions-item>
      <el-descriptions-item :label="`标准输出${result.stdoutTruncated ? '（已截断）' : ''}`">
        <pre>{{ result.stdout ?? '—' }}</pre>
      </el-descriptions-item>
      <el-descriptions-item :label="`标准错误${result.stderrTruncated ? '（已截断）' : ''}`">
        <pre>{{ result.stderr ?? '—' }}</pre>
      </el-descriptions-item>
      <el-descriptions-item label="自定义输入"><pre>{{ result.customInput || '—' }}</pre></el-descriptions-item>
      <el-descriptions-item label="受理时间">{{ formatTime(result.createdAt) }}</el-descriptions-item>
    </el-descriptions>
  </div>
</template>

<style scoped>
.block {
  margin-bottom: 16px;
}
pre {
  margin: 0;
  white-space: pre-wrap;
  word-break: break-all;
}
</style>
