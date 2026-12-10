<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { getSubmissions } from '@/api/submissions'
import { errorAction } from '@/lib/error-action'
import { formatTime, submissionStatusLabels, verdictLabels, verdictType } from '@/lib/format'
import type { SubmissionQuery, SubmissionStatus, SubmissionSummary, Verdict } from '@/types/api'

const router = useRouter()
const loading = ref(false)
const items = ref<SubmissionSummary[]>([])
const total = ref(0)
const query = reactive<SubmissionQuery>({
  problemId: '',
  verdict: '',
  status: '',
  pageNum: 1,
  pageSize: 10,
})

const verdicts: Verdict[] = ['AC', 'WA', 'CE', 'TLE', 'MLE', 'RE', 'OLE', 'SE']
const statuses: SubmissionStatus[] = ['QUEUED', 'RUNNING', 'FINISHED', 'FAILED']

async function load() {
  loading.value = true
  try {
    const page = await getSubmissions(query)
    items.value = page.items
    total.value = page.total
  } catch (error) {
    items.value = []
    total.value = 0
    ElMessage.error(errorAction(error).message)
  } finally {
    loading.value = false
  }
}

function search() {
  query.pageNum = 1
  void load()
}

function openSubmission(row: SubmissionSummary) {
  void router.push(`/submissions/${row.id}`)
}

onMounted(load)
</script>

<template>
  <div>
    <h1>提交历史</h1>
    <el-form inline @submit.prevent="search">
      <el-form-item label="题目编号">
        <el-input
          v-model="query.problemId"
          placeholder="题目 ID"
          clearable
          style="width: 150px"
          @keyup.enter="search"
        />
      </el-form-item>
      <el-form-item label="有效结果">
        <el-select v-model="query.verdict" clearable placeholder="全部" style="width: 130px">
          <el-option v-for="v in verdicts" :key="v" :label="verdictLabels[v]" :value="v" />
        </el-select>
      </el-form-item>
      <el-form-item label="生命周期">
        <el-select v-model="query.status" clearable placeholder="全部" style="width: 130px">
          <el-option v-for="s in statuses" :key="s" :label="submissionStatusLabels[s]" :value="s" />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" @click="search">筛选</el-button>
      </el-form-item>
    </el-form>

    <el-table
      v-loading="loading"
      :data="items"
      stripe
      class="submission-table"
      @row-click="openSubmission"
    >
      <el-table-column prop="id" label="提交编号" min-width="170" />
      <el-table-column label="题目" min-width="180">
        <template #default="{ row }">{{ row.problemNo }}. {{ row.problemTitle }}</template>
      </el-table-column>
      <el-table-column prop="language" label="语言" width="100" />
      <el-table-column label="状态" width="110">
        <template #default="{ row }">
          {{ submissionStatusLabels[row.status as SubmissionStatus] ?? row.status }}
        </template>
      </el-table-column>
      <el-table-column label="有效结果" width="120">
        <template #default="{ row }">
          <el-tag
            v-if="row.effectiveVerdict"
            :type="verdictType(row.effectiveVerdict)"
            size="small"
          >
            {{ row.effectiveVerdict }}
          </el-tag>
          <template v-else>—</template>
        </template>
      </el-table-column>
      <el-table-column label="受理时间" min-width="170">
        <template #default="{ row }">{{ formatTime(row.acceptedAt) }}</template>
      </el-table-column>
      <template #empty>
        <el-empty description="暂无提交记录" />
      </template>
    </el-table>

    <el-pagination
      v-model:current-page="query.pageNum"
      v-model:page-size="query.pageSize"
      :total="total"
      :page-sizes="[10, 20, 50]"
      layout="total, sizes, prev, pager, next"
      background
      class="pager"
      @current-change="load"
      @size-change="search"
    />
  </div>
</template>

<style scoped>
.pager {
  margin-top: 16px;
  justify-content: flex-end;
}
.submission-table :deep(.el-table__row) {
  cursor: pointer;
}
</style>
