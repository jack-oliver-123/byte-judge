<script setup lang="ts">
import { onMounted, onBeforeUnmount, ref } from 'vue'
import { useRoute } from 'vue-router'
import { getRun } from '@/api/submissions'
import { isTerminal, POLL_INTERVAL_MS, errorMessage, seMessage, withTimeout } from '@/lib/poll'
import { formatDuration, formatMemory, formatTime, verdictLabels } from '@/lib/format'
import type { RunResult } from '@/types/api'

const route = useRoute()
const result = ref<RunResult | null>(null)
const notice = ref('')
const loading = ref(true)
let timer: number | undefined
let generation = 0

function stop() {
  if (timer !== undefined) window.clearTimeout(timer)
  timer = undefined
}

async function refresh(current: number) {
  const timeout = withTimeout(undefined, 8000)
  try {
    const data = await getRun(String(route.params.id), timeout.signal)
    if (current !== generation) return
    result.value = data
    if (data.verdict === 'SE') {
      notice.value = seMessage(data.id, null)
      return
    }
    if (!isTerminal(data.status, data.verdict ?? null)) {
      timer = window.setTimeout(() => void refresh(current), POLL_INTERVAL_MS)
    }
  } catch (error) {
    if (current === generation) notice.value = errorMessage(error)
  } finally {
    timeout.cancel()
    if (current === generation) loading.value = false
  }
}

onMounted(() => {
  generation++
  void refresh(generation)
})
onBeforeUnmount(stop)
</script>

<template>
  <div v-loading="loading">
    <h1>运行结果</h1>
    <el-alert v-if="notice" :title="notice" type="warning" show-icon class="block" />
    <el-descriptions v-if="result" :column="1" border>
      <el-descriptions-item label="运行编号">{{ result.id }}</el-descriptions-item>
      <el-descriptions-item label="状态">{{ result.status }}</el-descriptions-item>
      <el-descriptions-item label="判定">
        {{
          result.verdict
            ? `${verdictLabels[result.verdict]}（${result.verdict}）`
            : '运行完成（不比较答案）'
        }}
      </el-descriptions-item>
      <el-descriptions-item label="标准输出{{ result.stdoutTruncated ? '（已截断）' : '' }}">
        <pre>{{ result.stdout ?? '—' }}</pre>
      </el-descriptions-item>
      <el-descriptions-item label="标准错误{{ result.stderrTruncated ? '（已截断）' : '' }}">
        <pre>{{ result.stderr ?? '—' }}</pre>
      </el-descriptions-item>
      <el-descriptions-item label="编译诊断">
        <pre>{{ result.compileDiagnostics ?? '—' }}</pre>
      </el-descriptions-item>
      <el-descriptions-item label="时间">{{ formatDuration(result.timeMs) }}</el-descriptions-item>
      <el-descriptions-item label="内存">{{ formatMemory(result.memoryKb) }}</el-descriptions-item>
      <el-descriptions-item label="结束时间">{{
        formatTime(result.finishedAt)
      }}</el-descriptions-item>
    </el-descriptions>
    <p v-if="result && !isTerminal(result.status, result.verdict)" class="hint">
      运行进行中：页面每 {{ POLL_INTERVAL_MS / 1000 }} 秒读取一次结果，终态后停止。
    </p>
  </div>
</template>

<style scoped>
.block {
  margin-bottom: 16px;
}
.hint {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
pre {
  margin: 0;
  white-space: pre-wrap;
  word-break: break-all;
}
</style>
