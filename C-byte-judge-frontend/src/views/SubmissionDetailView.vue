<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { getSubmission, getSubmissionRounds } from '@/api/submissions'
import { errorAction, hasApiCode, ApiCode } from '@/lib/error-action'
import { POLL_INTERVAL_MS } from '@/lib/poll'
import { formatTime, submissionStatusLabels, verdictLabels, verdictType } from '@/lib/format'
import type { SubmissionRound, SubmissionStatus, SubmissionSummary, Verdict } from '@/types/api'

const route = useRoute()
const detail = ref<SubmissionSummary | null>(null)
const rounds = ref<SubmissionRound[]>([])
const loading = ref(false)
const notice = ref('')
let timer: number | undefined
let generation = 0
let waitingPolls = 0
const MAX_WAITING_POLLS = 3 // 等待判题结果时有限次查询，之后可手动刷新。

function stopPolling() {
  if (timer !== undefined) window.clearTimeout(timer)
  timer = undefined
}

function schedule(current: number) {
  stopPolling()
  timer = window.setTimeout(() => void refresh(current), POLL_INTERVAL_MS)
}

async function refresh(current: number) {
  if (current !== generation) return
  try {
    // GET /submissions/{id} 返回 SubmissionRecord，不含 rounds。
    const data = await getSubmission(String(route.params.id))
    if (current !== generation) return
    detail.value = data
    const freshRounds = await getSubmissionRounds(String(data.id))
    if (current !== generation) return
    rounds.value = freshRounds
    // WAITING 表示仍在等待判题结果；有限次查询后停止并提示手动刷新。
    if (data.status === 'WAITING') {
      waitingPolls++
      if (waitingPolls < MAX_WAITING_POLLS) schedule(current)
      else notice.value = '提交已受理，仍在等待判题结果；暂未自动刷新，请手动刷新查看最新状态。'
    }
  } catch (error) {
    if (current !== generation) return
    notice.value = hasApiCode(error, ApiCode.Unauthenticated)
      ? '登录已失效，请重新登录后查看提交。'
      : errorAction(error).message
  }
}

onMounted(() => {
  generation++
  loading.value = true
  void refresh(generation).finally(() => (loading.value = false))
})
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
        <el-descriptions-item label="题目 ID">{{ detail.problemId }}</el-descriptions-item>
        <el-descriptions-item label="阅读版本">{{ detail.readVersionId }}</el-descriptions-item>
        <el-descriptions-item label="状态">
          {{ submissionStatusLabels[detail.status as SubmissionStatus] ?? detail.status }}
        </el-descriptions-item>
        <el-descriptions-item label="有效结果">
          <el-tag v-if="detail.effectiveVerdict" :type="verdictType(detail.effectiveVerdict)">
            {{ verdictLabels[detail.effectiveVerdict as Verdict] }}
          </el-tag>
          <template v-else>—</template>
        </el-descriptions-item>
        <el-descriptions-item label="语言">{{ detail.language }}</el-descriptions-item>
        <el-descriptions-item label="环境">{{ detail.environmentId }}</el-descriptions-item>
        <el-descriptions-item label="场景">{{ detail.scenario }}</el-descriptions-item>
        <el-descriptions-item label="竞赛编号">{{ detail.contestId ?? '—' }}</el-descriptions-item>
        <el-descriptions-item label="可信历史版本">
          {{ detail.verifiedVersionId ?? '无法确认（旧记录）' }}
        </el-descriptions-item>
        <el-descriptions-item label="受理时间（北京时间）">
          {{ formatTime(detail.createdAt) }}
        </el-descriptions-item>
      </el-descriptions>
      <el-alert
        v-if="detail.status === 'WAITING'"
        type="info"
        :closable="false"
        class="block"
        title="提交已受理，正在等待判题结果；请稍后手动刷新查看最新状态。"
      />

      <el-alert
        v-if="!detail.verifiedVersionId"
        type="info"
        :closable="false"
        class="block"
        title="此旧提交缺少可信版本绑定，无法确认当时阅读的题面；不会以当前版本冒充历史版本。"
      />

      <el-card header="源码" class="block">
        <pre class="source-block">{{ detail.sourceCode }}</pre>
      </el-card>

      <el-card header="轮次" class="block">
        <p v-if="!rounds.length" class="hint">暂无轮次信息。</p>
        <div v-for="round in rounds" :key="round.id" class="round-block">
          <h4>
            第 {{ round.roundNo }} 轮 — {{ round.status }}
            <el-tag v-if="round.verdict" :type="verdictType(round.verdict)" size="small">
              {{ verdictLabels[round.verdict as Verdict] }}
            </el-tag>
          </h4>
          <p v-if="round.diagnostics" class="hint">诊断：{{ round.diagnostics }}</p>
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
