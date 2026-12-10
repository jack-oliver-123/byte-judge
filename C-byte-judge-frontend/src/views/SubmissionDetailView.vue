<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { getSubmission, getSubmissionRounds } from '@/api/submissions'
import { hasApiCode, ApiCode } from '@/lib/error-action'
import { errorMessage, isTerminal, POLL_INTERVAL_MS, seMessage, withTimeout } from '@/lib/poll'
import {
  formatDuration,
  formatMemory,
  formatTime,
  submissionStatusLabels,
  verdictLabels,
  verdictType,
} from '@/lib/format'
import type { SubmissionDetail, SubmissionRound, SubmissionStatus } from '@/types/api'

const route = useRoute()
const detail = ref<SubmissionDetail | null>(null)
const rounds = ref<SubmissionRound[]>([])
const loading = ref(false)
const notice = ref('')

let timer: number | undefined
let generation = 0

function stopPolling() {
  if (timer !== undefined) window.clearTimeout(timer)
  timer = undefined
}

function schedule(current: number) {
  stopPolling()
  timer = window.setTimeout(() => void refreshDetail(current), POLL_INTERVAL_MS)
}

async function loadRounds(id: string, current: number) {
  const timeout = withTimeout(undefined, 15000)
  try {
    const data = await getSubmissionRounds(id, timeout.signal)
    if (current === generation) rounds.value = data
  } catch {
    // 轮次是补充信息，详情本身失败才提示。
  } finally {
    timeout.cancel()
  }
}

async function refreshDetail(current: number) {
  if (current !== generation) return
  stopPolling()
  const timeout = withTimeout(undefined, 15000)
  try {
    const data = await getSubmission(String(route.params.id), timeout.signal)
    if (current !== generation) return
    detail.value = data
    if (data.effectiveVerdict === 'SE') {
      notice.value = seMessage(data.id, null)
    }
    if (!isTerminal(data.status, data.effectiveVerdict)) {
      await loadRounds(data.id, current)
      if (current === generation) schedule(current)
    } else {
      await loadRounds(data.id, current)
    }
  } catch (error) {
    if (current !== generation) return
    if (hasApiCode(error, ApiCode.Unauthenticated)) {
      notice.value = '登录已失效，请重新登录后查看提交。'
      return
    }
    notice.value = errorMessage(error)
  } finally {
    timeout.cancel()
  }
}

async function load() {
  const current = ++generation
  loading.value = true
  notice.value = ''
  try {
    await refreshDetail(current)
  } finally {
    if (current === generation) loading.value = false
  }
}

function roundStatusLabel(status: string): string {
  return submissionStatusLabels[status as SubmissionStatus] ?? status
}

onMounted(load)
onBeforeUnmount(() => {
  generation++
  stopPolling()
})
</script>

<template>
  <div v-loading="loading">
    <h1>提交详情</h1>
    <el-alert v-if="notice" :title="notice" type="warning" show-icon class="block" />
    <template v-if="detail">
      <el-descriptions :column="2" border class="block">
        <el-descriptions-item label="提交编号">{{ detail.id }}</el-descriptions-item>
        <el-descriptions-item label="题目">
          <router-link :to="`/problems/${detail.problemId}`">
            {{ detail.problemNo }}. {{ detail.problemTitle }}
          </router-link>
        </el-descriptions-item>
        <el-descriptions-item label="状态">
          {{ submissionStatusLabels[detail.status] }}
        </el-descriptions-item>
        <el-descriptions-item label="有效结果">
          <el-tag v-if="detail.effectiveVerdict" :type="verdictType(detail.effectiveVerdict)">
            {{ verdictLabels[detail.effectiveVerdict] }}（{{ detail.effectiveVerdict }}）
          </el-tag>
          <template v-else>—</template>
        </el-descriptions-item>
        <el-descriptions-item label="语言">{{ detail.language }}</el-descriptions-item>
        <el-descriptions-item label="受理时间">{{
          formatTime(detail.acceptedAt)
        }}</el-descriptions-item>
        <el-descriptions-item label="题目版本">{{ detail.versionId ?? '—' }}</el-descriptions-item>
        <el-descriptions-item label="环境">{{ detail.environmentId ?? '—' }}</el-descriptions-item>
      </el-descriptions>
      <p v-if="!isTerminal(detail.status, detail.effectiveVerdict)" class="hint">
        评测进行中：页面每 {{ POLL_INTERVAL_MS / 1000 }} 秒读取一次最新状态，终态后停止。
      </p>

      <el-card header="源码" class="block">
        <pre class="source-block">{{ detail.source }}</pre>
      </el-card>

      <el-card header="轮次" class="block">
        <p v-if="!rounds.length" class="hint">暂无轮次信息。</p>
        <div v-for="round in rounds" :key="round.roundNo" class="round-block">
          <h4>
            第 {{ round.roundNo }} 轮 — {{ roundStatusLabel(round.status) }}
            <el-tag v-if="round.verdict" :type="verdictType(round.verdict)" size="small">
              {{ verdictLabels[round.verdict] }}（{{ round.verdict }}）
            </el-tag>
          </h4>
          <p class="hint">
            时间：{{ formatDuration(round.timeUsedMs) }}　内存：
            {{ formatMemory(round.memoryUsedKiB) }}　结束：{{ formatTime(round.finishedAt) }}
          </p>
          <el-alert v-if="round.compileMessage" type="error" :closable="false" title="编译诊断">
            <pre class="source-block">{{ round.compileMessage }}</pre>
          </el-alert>
          <el-table v-if="round.cases?.length" :data="round.cases" size="small">
            <el-table-column prop="caseNo" label="测试点" width="90" />
            <el-table-column label="结果">
              <template #default="{ row }">
                <template v-if="row.verdict">
                  {{ verdictLabels[row.verdict as keyof typeof verdictLabels] }}（{{
                    row.verdict
                  }}）
                </template>
                <template v-else>未执行</template>
              </template>
            </el-table-column>
          </el-table>
        </div>
      </el-card>
    </template>
  </div>
</template>

<style scoped>
.block {
  margin-bottom: 16px;
}
.source-block {
  white-space: pre-wrap;
  word-break: break-all;
}
.round-block {
  margin-bottom: 16px;
}
.hint {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
</style>
