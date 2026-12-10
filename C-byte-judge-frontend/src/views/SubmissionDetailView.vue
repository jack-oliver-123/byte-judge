<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { getSubmission, getSubmissionRounds } from '@/api/submissions'
import { errorMessage } from '@/lib/poll'
import type { SubmissionDetail, SubmissionRound } from '@/types/api'

const route = useRoute()
const detail = ref<SubmissionDetail | null>(null)
const rounds = ref<SubmissionRound[]>([])
const loading = ref(false)
const notice = ref('')

async function load() {
  loading.value = true
  notice.value = ''
  const id = String(route.params.id)
  try {
    detail.value = await getSubmission(id)
  } catch (error) {
    notice.value = errorMessage(error)
    detail.value = null
  } finally {
    loading.value = false
  }
  try {
    rounds.value = await getSubmissionRounds(id)
  } catch {
    // 详情已加载，轮次是补充信息。
  }
}

onMounted(load)
</script>

<template>
  <div v-loading="loading">
    <h1>提交详情</h1>
    <el-alert v-if="notice" :title="notice" type="warning" show-icon class="block" />
    <template v-if="detail">
      <el-descriptions :column="2" border class="block">
        <el-descriptions-item label="提交编号">{{ detail.id }}</el-descriptions-item>
        <el-descriptions-item label="题目">{{ detail.problemNo }}. {{ detail.problemTitle }} ({{ detail.versionId ?? '—' }})</el-descriptions-item>
        <el-descriptions-item label="状态">{{ detail.status }}</el-descriptions-item>
        <el-descriptions-item label="有效结果">{{ detail.effectiveVerdict ?? '—' }}</el-descriptions-item>
        <el-descriptions-item label="语言">{{ detail.language }}</el-descriptions-item>
        <el-descriptions-item label="受理时间">{{ detail.acceptedAt ?? '—' }}</el-descriptions-item>
      </el-descriptions>

      <el-card header="源码" class="block">
        <pre class="source-block">{{ detail.source }}</pre>
      </el-card>

      <el-card header="轮次" class="block">
        <div v-for="round in rounds" :key="round.roundNo" class="round-block">
          <h4>第 {{ round.roundNo }} 轮 — {{ round.status }} / {{ round.verdict ?? '—' }}</h4>
          <p>时间：{{ round.timeUsedMs ?? '—' }} ms　内存：{{ round.memoryUsedKiB ?? '—' }} KiB</p>
          <p v-if="round.compileMessage">编译诊断：<pre>{{ round.compileMessage }}</pre></p>
          <el-table v-if="round.cases?.length" :data="round.cases" size="small">
            <el-table-column prop="caseNo" label="测试点" width="90" />
            <el-table-column label="结果">
              <template #default="{ row }">{{ row.verdict ?? '—' }}</template>
            </el-table-column>
          </el-table>
        </div>
        <p v-if="!rounds.length">暂无轮次信息。</p>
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
</style>
